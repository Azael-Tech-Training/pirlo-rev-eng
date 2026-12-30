package handlers

import (
	"encoding/json"
	"net/http"
	"net/url"
	"strings"
	"time"

	"streaming-lab/internal/upstream"
)

// Stable JSON contract shared by the web UI, desktop shells and TV clients.

type apiOption struct {
	Label string `json:"label"`
	URL   string `json:"url"`
	Kind  string `json:"kind"`
}

type apiEvent struct {
	Title   string      `json:"title"`
	Time    string      `json:"time"`
	League  string      `json:"league"`
	Options []apiOption `json:"options"`
}

type apiMeta struct {
	SourceURL  string `json:"sourceUrl"`
	FetchedAt  string `json:"fetchedAt"`
	DurationMs int64  `json:"durationMs"`
	CacheHit   bool   `json:"cacheHit"`
}

type apiEventsResponse struct {
	Events      []apiEvent `json:"events"`
	OptionCount int        `json:"optionCount"`
	Meta        apiMeta    `json:"meta"`
}

type apiResolveResponse struct {
	Type     string `json:"type"`
	URL      string `json:"url"`
	KID      string `json:"kid,omitempty"`
	Key      string `json:"key,omitempty"`
	HLSProxy string `json:"hlsProxy,omitempty"`
}

type apiError struct {
	Error string `json:"error"`
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}

// HandleAPIEvents returns the agenda as JSON so non-HTML clients (desktop, TV)
// can render their own UI without scraping the Datastar page.
func (a *App) HandleAPIEvents(w http.ResponseWriter, r *http.Request) {
	force := r.URL.Query().Get("refresh") == "1"
	snap, err := a.Upstream.GetEvents(r.Context(), force)
	if err != nil {
		writeJSON(w, http.StatusBadGateway, apiError{Error: err.Error()})
		return
	}

	resp := apiEventsResponse{
		Events:      make([]apiEvent, 0, len(snap.Events)),
		OptionCount: snap.OptionCount(),
		Meta: apiMeta{
			SourceURL:  snap.Meta.SourceURL,
			FetchedAt:  snap.Meta.FetchedAt.UTC().Format(time.RFC3339),
			DurationMs: snap.Meta.DurationMs,
			CacheHit:   snap.Meta.CacheHit,
		},
	}
	for _, e := range snap.Events {
		ev := apiEvent{
			Title:   e.Title,
			Time:    e.Time,
			League:  e.League,
			Options: make([]apiOption, 0, len(e.Options)),
		}
		for _, o := range e.Options {
			ev.Options = append(ev.Options, apiOption{
				Label: o.Label,
				URL:   o.URL,
				Kind:  string(o.Kind),
			})
		}
		resp.Events = append(resp.Events, ev)
	}
	writeJSON(w, http.StatusOK, resp)
}

// HandleAPIResolve turns a player-page URL into a concrete stream descriptor.
// HLS responses also carry a ready-to-use proxy path.
func (a *App) HandleAPIResolve(w http.ResponseWriter, r *http.Request) {
	raw := strings.TrimSpace(r.URL.Query().Get("url"))
	if raw == "" {
		raw = strings.TrimSpace(r.URL.Query().Get("u"))
	}
	if raw == "" || (!strings.HasPrefix(raw, "http://") && !strings.HasPrefix(raw, "https://")) {
		writeJSON(w, http.StatusBadRequest, apiError{Error: "parámetro url inválido"})
		return
	}

	rs, err := a.Upstream.Resolve(r.Context(), raw)
	if err != nil {
		writeJSON(w, http.StatusBadGateway, apiError{Error: err.Error()})
		return
	}

	resp := apiResolveResponse{
		Type: string(rs.Type),
		URL:  rs.URL,
		KID:  rs.KID,
		Key:  rs.Key,
	}
	if rs.Type == upstream.StreamHLS {
		resp.HLSProxy = "/api/hls?u=" + url.QueryEscape(rs.URL)
	}
	writeJSON(w, http.StatusOK, resp)
}
