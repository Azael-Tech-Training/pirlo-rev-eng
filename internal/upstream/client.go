package upstream

import (
	"context"
	"encoding/base64"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"time"

	"streaming-lab/internal/store"
)

const DefaultHomeURL = "https://tarjetaroja.com.pk/en"

// Config configures the upstream agenda client.
type Config struct {
	HomeURL  string
	Timeout  time.Duration
	CacheTTL time.Duration
}

// Client fetches and parses the upstream agenda with TTL caching and
// singleflight deduplication.
type Client struct {
	cfg        Config
	httpClient *http.Client

	mu      sync.RWMutex
	snap    *store.EventsSnapshot
	expires time.Time

	flight flightGroup[*store.EventsSnapshot]
}

func NewClient(cfg Config) *Client {
	if cfg.HomeURL == "" {
		cfg.HomeURL = DefaultHomeURL
	}
	if cfg.Timeout <= 0 {
		cfg.Timeout = 15 * time.Second
	}
	if cfg.CacheTTL < 0 {
		cfg.CacheTTL = 0
	}
	return &Client{
		cfg:        cfg,
		httpClient: &http.Client{Timeout: cfg.Timeout},
	}
}

func (c *Client) Config() Config { return c.cfg }

// GetEvents fetches the agenda (optionally forcing a live refresh).
func (c *Client) GetEvents(ctx context.Context, forceRefresh bool) (*store.EventsSnapshot, error) {
	if !forceRefresh && c.cfg.CacheTTL > 0 {
		c.mu.RLock()
		snap, exp := c.snap, c.expires
		c.mu.RUnlock()
		if snap != nil && time.Now().Before(exp) {
			cp := *snap
			cp.Meta.CacheHit = true
			return &cp, nil
		}
	}

	return c.flight.Do(func() (*store.EventsSnapshot, error) {
		start := time.Now()
		body, err := c.fetchURL(ctx, c.cfg.HomeURL)
		if err != nil {
			return nil, err
		}
		events, err := ParseFixtures(body)
		if err != nil {
			return nil, fmt.Errorf("parse fixtures from %s: %w", c.cfg.HomeURL, err)
		}
		snap := &store.EventsSnapshot{
			Events: events,
			Meta: store.FetchMeta{
				SourceURL:  c.cfg.HomeURL,
				FetchedAt:  time.Now(),
				DurationMs: time.Since(start).Milliseconds(),
			},
		}
		if c.cfg.CacheTTL > 0 {
			c.mu.Lock()
			c.snap = snap
			c.expires = time.Now().Add(c.cfg.CacheTTL)
			c.mu.Unlock()
		}
		return snap, nil
	})
}

func (c *Client) fetchURL(ctx context.Context, target string) ([]byte, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, target, nil)
	if err != nil {
		return nil, fmt.Errorf("build request for %s: %w", target, err)
	}
	req.Header.Set("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
	req.Header.Set("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
	req.Header.Set("Accept-Language", "es-MX,es;q=0.9")

	resp, err := c.httpClient.Do(req)
	if err != nil {
		return nil, fmt.Errorf("http GET %s: %w", target, err)
	}
	defer resp.Body.Close()

	body, err := io.ReadAll(io.LimitReader(resp.Body, 8<<20))
	if err != nil {
		return nil, fmt.Errorf("read body from %s: %w", target, err)
	}
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("upstream %s returned HTTP %d", target, resp.StatusCode)
	}
	return body, nil
}

// StreamType is the kind of resolved stream behind an option.
type StreamType string

const (
	StreamDASH   StreamType = "dash"
	StreamHLS    StreamType = "hls"
	StreamIframe StreamType = "iframe"
)

// ResolvedStream is the playable stream extracted from a player page.
type ResolvedStream struct {
	Type StreamType
	URL  string // MPD, m3u8, or iframe page URL
	KID  string // ClearKey key id (dash only)
	Key  string // ClearKey key (dash only)
}

// Resolve fetches a player page and extracts the underlying stream so it can be
// played natively (DASH+ClearKey or HLS), avoiding third-party players/ads.
func (c *Client) Resolve(ctx context.Context, raw string) (*ResolvedStream, error) {
	body, finalURL, err := c.fetchPage(ctx, raw, raw)
	if err != nil {
		return &ResolvedStream{Type: StreamIframe, URL: raw}, nil
	}
	if rs := detectStream(body, finalURL); rs != nil {
		return rs, nil
	}
	// Follow one level of iframe (e.g. tvf90 /1.php -> /5.php).
	if iframe := findIframe(body); iframe != "" {
		u := absolutize(iframe, finalURL)
		if b2, fu2, err := c.fetchPage(ctx, u, raw); err == nil {
			if rs := detectStream(b2, fu2); rs != nil {
				return rs, nil
			}
		}
	}
	return &ResolvedStream{Type: StreamIframe, URL: raw}, nil
}

func detectStream(body []byte, baseURL string) *ResolvedStream {
	if rs := parseBitmovinDASH(body); rs != nil {
		return rs
	}
	if hls := findM3U8(string(body)); hls != "" {
		return &ResolvedStream{Type: StreamHLS, URL: absolutize(hls, baseURL)}
	}
	return nil
}

var (
	obfuscatedRe = regexp.MustCompile(`_p="([^"]+)"\s*,\s*_k=(\d+)`)
	mpdVarRe     = regexp.MustCompile(`u="(https?://[^"]+\.mpd[^"]*)"`)
	kidVarRe     = regexp.MustCompile(`i="([0-9a-fA-F]{32})"`)
	keyVarRe     = regexp.MustCompile(`k="([0-9a-fA-F]{32})"`)
	m3u8Re       = regexp.MustCompile(`https?://[^"'\s]+\.m3u8[^"'\s]*`)
	iframeRe     = regexp.MustCompile(`(?is)<iframe[^>]+src="([^"]+)"`)
)

// parseBitmovinDASH decodes the XOR-obfuscated player script used by tv-90.com
// and returns the DASH MPD URL plus its ClearKey id/key.
func parseBitmovinDASH(body []byte) *ResolvedStream {
	m := obfuscatedRe.FindSubmatch(body)
	if len(m) < 3 {
		return nil
	}
	raw, err := base64.StdEncoding.DecodeString(string(m[1]))
	if err != nil {
		return nil
	}
	k, _ := strconv.Atoi(string(m[2]))
	decoded := make([]byte, len(raw))
	for i, b := range raw {
		decoded[i] = b ^ byte((k+i)&0xff)
	}
	js := string(decoded)
	mpd := mpdVarRe.FindStringSubmatch(js)
	kid := kidVarRe.FindStringSubmatch(js)
	key := keyVarRe.FindStringSubmatch(js)
	if len(mpd) < 2 || len(kid) < 2 || len(key) < 2 {
		return nil
	}
	return &ResolvedStream{
		Type: StreamDASH,
		URL:  mpd[1],
		KID:  strings.ToLower(kid[1]),
		Key:  strings.ToLower(key[1]),
	}
}

func findM3U8(s string) string {
	return m3u8Re.FindString(s)
}

func findIframe(body []byte) string {
	m := iframeRe.FindSubmatch(body)
	if len(m) < 2 {
		return ""
	}
	return string(m[1])
}

func absolutize(ref, base string) string {
	if strings.HasPrefix(ref, "http://") || strings.HasPrefix(ref, "https://") {
		return ref
	}
	if strings.HasPrefix(ref, "//") {
		return "https:" + ref
	}
	b, err := url.Parse(base)
	if err != nil {
		return ref
	}
	r, err := url.Parse(ref)
	if err != nil {
		return ref
	}
	return b.ResolveReference(r).String()
}

// fetchPage fetches a player page with a browser-like UA and an optional referer.
func (c *Client) fetchPage(ctx context.Context, target, referer string) ([]byte, string, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, target, nil)
	if err != nil {
		return nil, target, err
	}
	req.Header.Set("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
	req.Header.Set("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
	if referer != "" {
		req.Header.Set("Referer", referer)
	}
	resp, err := c.httpClient.Do(req)
	if err != nil {
		return nil, target, err
	}
	defer resp.Body.Close()
	body, err := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
	if err != nil {
		return nil, target, err
	}
	if resp.StatusCode != http.StatusOK {
		return nil, target, fmt.Errorf("HTTP %d", resp.StatusCode)
	}
	return body, resp.Request.URL.String(), nil
}

const browserUA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

// OpenStream GETs an HLS manifest or media segment with browser-like headers so
// the request originates from this server (matching the /5.php token's IP).
// An optional Range header is forwarded for byte-range segment requests.
func (c *Client) OpenStream(ctx context.Context, target, rangeHeader string) (*http.Response, error) {
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, target, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", browserUA)
	req.Header.Set("Accept", "*/*")
	req.Header.Set("Referer", "https://tvf90.com/")
	if rangeHeader != "" {
		req.Header.Set("Range", rangeHeader)
	}
	return c.httpClient.Do(req)
}

// HLSChannel extracts the channel name from a manifest path like /disney15/mono.m3u8.
func HLSChannel(manifestURL string) string {
	u, err := url.Parse(manifestURL)
	if err != nil {
		return ""
	}
	parts := strings.Split(strings.Trim(u.Path, "/"), "/")
	if len(parts) == 0 || parts[0] == "" {
		return ""
	}
	return parts[0]
}

// RefreshHLS re-resolves a fresh m3u8 for the channel behind manifestURL by
// re-hitting tvf90's /5.php (which mints a new, IP-bound token).
func (c *Client) RefreshHLS(ctx context.Context, manifestURL string) (string, error) {
	ch := HLSChannel(manifestURL)
	if ch == "" {
		return "", fmt.Errorf("no channel in %s", manifestURL)
	}
	ref := "https://tvf90.com/1.php?stream=" + ch
	body, finalURL, err := c.fetchPage(ctx, "https://tvf90.com/5.php?stream="+ch, ref)
	if err != nil {
		return "", err
	}
	if hls := findM3U8(string(body)); hls != "" {
		return absolutize(hls, finalURL), nil
	}
	return "", fmt.Errorf("no m3u8 in refreshed page for %s", ch)
}

var uriAttrRe = regexp.MustCompile(`URI="([^"]+)"`)

// RewritePlaylist rewrites every URI in an HLS playlist (segment lines, key and
// map attributes) to route back through the local proxy.
func RewritePlaylist(baseURL string, body []byte) []byte {
	base, err := url.Parse(baseURL)
	if err != nil {
		base = nil
	}
	proxy := func(raw string) string {
		abs := raw
		if base != nil {
			if r, e := base.Parse(raw); e == nil {
				abs = r.String()
			}
		} else if u, e := url.Parse(raw); e == nil && u.IsAbs() {
			abs = u.String()
		}
		return "/api/hls?u=" + url.QueryEscape(abs)
	}
	lines := strings.Split(string(body), "\n")
	for i, ln := range lines {
		t := strings.TrimSpace(ln)
		if t == "" {
			continue
		}
		if strings.HasPrefix(t, "#") {
			lines[i] = uriAttrRe.ReplaceAllStringFunc(ln, func(m string) string {
				sub := uriAttrRe.FindStringSubmatch(m)
				if len(sub) < 2 {
					return m
				}
				return `URI="` + proxy(sub[1]) + `"`
			})
			continue
		}
		lines[i] = proxy(t)
	}
	return []byte(strings.Join(lines, "\n"))
}

// --- singleflight ---

type flightCall[T any] struct {
	wg  sync.WaitGroup
	val T
	err error
}

type flightGroup[T any] struct {
	mu   sync.Mutex
	call *flightCall[T]
}

func (g *flightGroup[T]) Do(fn func() (T, error)) (T, error) {
	g.mu.Lock()
	if g.call != nil {
		c := g.call
		g.mu.Unlock()
		c.wg.Wait()
		return c.val, c.err
	}
	c := &flightCall[T]{}
	c.wg.Add(1)
	g.call = c
	g.mu.Unlock()

	c.val, c.err = fn()
	c.wg.Done()

	g.mu.Lock()
	g.call = nil
	g.mu.Unlock()
	return c.val, c.err
}
