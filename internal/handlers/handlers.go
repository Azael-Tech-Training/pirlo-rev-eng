package handlers

import (
	"bufio"
	"bytes"
	"fmt"
	"html/template"
	"io"
	"net/http"
	"net/url"
	"os"
	"sort"
	"strings"

	"github.com/starfederation/datastar-go/datastar"

	"streaming-lab/internal/store"
	"streaming-lab/internal/upstream"
)

type App struct {
	Upstream  *upstream.Client
	homeTmpl  *template.Template
	playTmpl  *template.Template
	errorTmpl *template.Template
}

func New(client *upstream.Client, templatesDir string) (*App, error) {
	funcMap := template.FuncMap{
		"urlquery": url.QueryEscape,
		"umamiWebsiteID": func() string {
			return strings.TrimSpace(os.Getenv("UMAMI_WEBSITE_ID"))
		},
		"umamiDomains": func() string {
			return strings.TrimSpace(os.Getenv("UMAMI_DOMAINS"))
		},
		"umamiScriptURL": func() string {
			if u := strings.TrimSpace(os.Getenv("UMAMI_SCRIPT_URL")); u != "" {
				return u
			}
			return "https://pulse.alacranium.com/script.js"
		},
	}
	home, err := template.New("home.html").Funcs(funcMap).ParseFiles(
		templatesDir+"/layout.html",
		templatesDir+"/home.html",
	)
	if err != nil {
		return nil, fmt.Errorf("parse templates: %w", err)
	}
	play, err := template.New("player.html").Funcs(funcMap).ParseFiles(
		templatesDir+"/layout.html",
		templatesDir+"/player.html",
	)
	if err != nil {
		return nil, fmt.Errorf("parse player templates: %w", err)
	}
	errTmpl, err := template.New("error.html").Funcs(funcMap).ParseFiles(
		templatesDir+"/layout.html",
		templatesDir+"/error.html",
	)
	if err != nil {
		return nil, fmt.Errorf("parse error templates: %w", err)
	}
	return &App{Upstream: client, homeTmpl: home, playTmpl: play, errorTmpl: errTmpl}, nil
}

type LeagueFilter struct {
	Name   string
	Count  int
	Active bool
}

type PageChrome struct {
	Title        string
	Description  string
	Context      string
	ActiveNav    string
	SourceURL    string
	StatusLabel  string
	StatusCached bool
	CanRefresh   bool
	Leagues      []LeagueFilter
	ActiveLeague string
	TotalEvents  int
	NowTitle     string
	NowType      string
}

type EventView struct {
	Title   string
	Time    string
	League  string
	Options []store.EventOption
}

type LeagueRail struct {
	Name   string
	Slug   string
	Events []EventView
}

type HomePageData struct {
	PageChrome
	Featured    *EventView
	Rails       []LeagueRail
	EventCount  int
	OptionCount int
	Meta        store.FetchMeta
}

type PlayerPageData struct {
	PageChrome
	EventTitle  string
	Type        string
	TypeLabel   string
	StreamURL   string
	KID         string
	Key         string
	OriginalURL string
	Error       string
	Empty       bool
}

func slugify(s string) string {
	s = strings.ToLower(strings.TrimSpace(s))
	var b strings.Builder
	lastDash := false
	for _, r := range s {
		switch {
		case r >= 'a' && r <= 'z', r >= '0' && r <= '9':
			b.WriteRune(r)
			lastDash = false
		default:
			if !lastDash && b.Len() > 0 {
				b.WriteByte('-')
				lastDash = true
			}
		}
	}
	out := strings.Trim(b.String(), "-")
	if out == "" {
		return "liga"
	}
	return out
}

func streamTypeLabel(t string) string {
	switch t {
	case "dash":
		return "DASH + ClearKey"
	case "hls":
		return "HLS"
	case "iframe":
		return "Iframe"
	default:
		if t == "" {
			return "Señal"
		}
		return strings.ToUpper(t)
	}
}

func buildHomeData(snap *store.EventsSnapshot, activeLeague string) HomePageData {
	activeLeague = strings.TrimSpace(activeLeague)

	counts := make(map[string]int)
	for _, ev := range snap.Events {
		if ev.League != "" {
			counts[ev.League]++
		}
	}
	leagues := make([]LeagueFilter, 0, len(counts))
	for name, count := range counts {
		leagues = append(leagues, LeagueFilter{
			Name:   name,
			Count:  count,
			Active: strings.EqualFold(name, activeLeague),
		})
	}
	sort.Slice(leagues, func(i, j int) bool {
		return strings.ToLower(leagues[i].Name) < strings.ToLower(leagues[j].Name)
	})

	views := make([]EventView, 0, len(snap.Events))
	for _, ev := range snap.Events {
		if activeLeague != "" && !strings.EqualFold(ev.League, activeLeague) {
			continue
		}
		views = append(views, EventView{
			Title:   ev.Title,
			Time:    ev.Time,
			League:  ev.League,
			Options: ev.Options,
		})
	}

	var featured *EventView
	optionCount := 0
	for i := range views {
		optionCount += len(views[i].Options)
		if featured == nil || len(views[i].Options) > len(featured.Options) {
			featured = &views[i]
		}
	}

	rails := make([]LeagueRail, 0)
	railIndex := make(map[string]int)
	for _, ev := range views {
		name := strings.TrimSpace(ev.League)
		if name == "" {
			name = "Otros"
		}
		key := strings.ToLower(name)
		idx, ok := railIndex[key]
		if !ok {
			idx = len(rails)
			railIndex[key] = idx
			rails = append(rails, LeagueRail{Name: name, Slug: slugify(name)})
		}
		rails[idx].Events = append(rails[idx].Events, ev)
	}

	context := "Agenda en vivo"
	if activeLeague != "" {
		context = activeLeague
	}
	status := fmt.Sprintf("En vivo · %d ms", snap.Meta.DurationMs)
	if snap.Meta.CacheHit {
		status = "Caché"
	}

	return HomePageData{
		PageChrome: PageChrome{
			Title:        "Streaming Lab · Agenda en vivo",
			Description:  "Agenda en vivo con todas las señales de cada evento, reproductor DASH ClearKey, HLS e iframe — optimizado para Web y Android TV.",
			Context:      context,
			ActiveNav:    "home",
			SourceURL:    snap.Meta.SourceURL,
			StatusLabel:  status,
			StatusCached: snap.Meta.CacheHit,
			CanRefresh:   true,
			Leagues:      leagues,
			ActiveLeague: activeLeague,
			TotalEvents:  len(snap.Events),
		},
		Featured:    featured,
		Rails:       rails,
		EventCount:  len(views),
		OptionCount: optionCount,
		Meta:        snap.Meta,
	}
}

func (a *App) HandleHomePage(w http.ResponseWriter, r *http.Request) {
	force := r.URL.Query().Get("refresh") == "1"
	snap, err := a.Upstream.GetEvents(r.Context(), force)
	if err != nil {
		a.renderError(w, r, err)
		return
	}
	data := buildHomeData(snap, r.URL.Query().Get("liga"))
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	if err := a.homeTmpl.ExecuteTemplate(w, "layout.html", data); err != nil {
		http.Error(w, "render home", http.StatusInternalServerError)
	}
}

func (a *App) HandleHomeSSE(w http.ResponseWriter, r *http.Request) {
	force := r.URL.Query().Get("refresh") == "1"
	snap, err := a.Upstream.GetEvents(r.Context(), force)
	if err != nil {
		a.renderErrorSSE(w, r, err)
		return
	}
	data := buildHomeData(snap, r.URL.Query().Get("liga"))
	var buf bytes.Buffer
	if err := a.homeTmpl.ExecuteTemplate(&buf, "agenda_view", data); err != nil {
		http.Error(w, "render fragment", http.StatusInternalServerError)
		return
	}
	sse := datastar.NewSSE(w, r, datastar.WithCompression())
	_ = sse.PatchElements(buf.String())
	_ = sse.PatchElements(`<div id="agenda-alert" class="agenda-alert" role="alert" aria-live="assertive"></div>`)
}

func (a *App) HandleEventosPage(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	raw := q.Get("url")
	if raw == "" {
		raw = q.Get("u")
	}

	data := PlayerPageData{
		EventTitle:  strings.TrimSpace(q.Get("title")),
		OriginalURL: raw,
		Type:        "iframe",
		Empty:       raw == "",
	}
	chrome := PageChrome{
		Title:       "Streaming Lab · En vivo",
		Description: "Reproductor en vivo de Streaming Lab con señales DASH ClearKey, HLS e iframe.",
		Context:     "En vivo",
		ActiveNav:   "eventos",
		SourceURL:   a.Upstream.Config().HomeURL,
	}

	if raw == "" {
		chrome.Title = "Streaming Lab · Evento"
	} else {
		rs, err := a.Upstream.Resolve(r.Context(), raw)
		if err != nil {
			data.Error = "No se pudo resolver el evento: " + err.Error()
		} else {
			data.Type = string(rs.Type)
			data.StreamURL = rs.URL
			data.KID = rs.KID
			data.Key = rs.Key
			if rs.Type == upstream.StreamHLS {
				data.StreamURL = "/api/hls?u=" + url.QueryEscape(rs.URL)
			}
		}
	}

	data.TypeLabel = streamTypeLabel(data.Type)
	if data.EventTitle != "" {
		chrome.Title = "Streaming Lab · " + data.EventTitle
		chrome.Context = data.EventTitle
		data.NowTitle = data.EventTitle
		data.NowType = data.TypeLabel
	}
	data.PageChrome = chrome

	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	if err := a.playTmpl.ExecuteTemplate(w, "layout.html", data); err != nil {
		http.Error(w, "render player", http.StatusInternalServerError)
	}
}

// HandleHLSProxy streams HLS playlists and segments through this server so the
// browser never hits the rotating CDN directly. On a 403/404 manifest it
// re-resolves a fresh token and retries once.
func (a *App) HandleHLSProxy(w http.ResponseWriter, r *http.Request) {
	target := r.URL.Query().Get("u")
	if target == "" || (!strings.HasPrefix(target, "http://") && !strings.HasPrefix(target, "https://")) {
		http.Error(w, "parámetro u inválido", http.StatusBadRequest)
		return
	}

	resp, err := a.Upstream.OpenStream(r.Context(), target, r.Header.Get("Range"))
	if err != nil {
		http.Error(w, "upstream no disponible", http.StatusBadGateway)
		return
	}

	if (resp.StatusCode == http.StatusForbidden || resp.StatusCode == http.StatusNotFound) &&
		strings.Contains(target, ".m3u8") {
		resp.Body.Close()
		resp = nil
		if fresh, rerr := a.Upstream.RefreshHLS(r.Context(), target); rerr == nil && fresh != "" {
			if r2, e2 := a.Upstream.OpenStream(r.Context(), fresh, r.Header.Get("Range")); e2 == nil {
				if r2.StatusCode == http.StatusOK {
					resp = r2
					target = fresh
				} else {
					r2.Body.Close()
				}
			}
		}
		if resp == nil {
			http.Error(w, "canal fuera de línea o señal rechazada", http.StatusNotFound)
			return
		}
	}
	defer resp.Body.Close()

	br := bufio.NewReader(resp.Body)
	head, _ := br.Peek(7)
	if strings.HasPrefix(string(head), "#EXTM3U") {
		body, _ := io.ReadAll(io.LimitReader(br, 4<<20))
		out := upstream.RewritePlaylist(target, body)
		w.Header().Set("Content-Type", "application/vnd.apple.mpegurl")
		w.Header().Set("Cache-Control", "no-store")
		w.Header().Set("Access-Control-Allow-Origin", "*")
		_, _ = w.Write(out)
		return
	}

	if resp.StatusCode >= 400 {
		http.Error(w, "upstream respondió "+resp.Status, resp.StatusCode)
		return
	}
	if ct := resp.Header.Get("Content-Type"); ct != "" {
		w.Header().Set("Content-Type", ct)
	}
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.WriteHeader(resp.StatusCode)
	_, _ = io.Copy(w, br)
}

func (a *App) renderError(w http.ResponseWriter, r *http.Request, err error) {
	w.Header().Set("Content-Type", "text/html; charset=utf-8")
	w.WriteHeader(http.StatusBadGateway)
	data := map[string]any{
		"Title":       "Upstream no disponible",
		"Description": "Error al cargar la agenda en vivo de Streaming Lab.",
		"Context":     "Error",
		"ActiveNav":   "home",
		"SourceURL":   a.Upstream.Config().HomeURL,
		"Source":      a.Upstream.Config().HomeURL,
		"Error":       err.Error(),
	}
	if e := a.errorTmpl.ExecuteTemplate(w, "layout.html", data); e != nil {
		http.Error(w, err.Error(), http.StatusBadGateway)
	}
}

func (a *App) renderErrorSSE(w http.ResponseWriter, r *http.Request, err error) {
	sse := datastar.NewSSE(w, r, datastar.WithCompression())
	msg := template.HTMLEscapeString(err.Error())
	_ = sse.PatchElements(`<div id="agenda-alert" class="agenda-alert" role="alert" aria-live="assertive">No se pudo actualizar: ` + msg + `</div>`)
}
