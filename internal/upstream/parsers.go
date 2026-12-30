package upstream

import (
	"encoding/json"
	"errors"
	"strings"

	"streaming-lab/internal/store"
)

// fixtureJSON mirrors the serialized fixture objects embedded in the page.
type fixtureJSON struct {
	CategoryName string `json:"categoryName"`
	TeamA        string `json:"teamA"`
	TeamB        string `json:"teamB"`
	Time         string `json:"time"`
	Players      []struct {
		Name string `json:"name"`
		URL  string `json:"url"`
	} `json:"players"`
}

// ParseFixtures extracts the `"fixtures":[...]` JSON array that the Next.js
// page embeds inside its RSC flight payload (quotes escaped as \").
func ParseFixtures(body []byte) ([]store.Event, error) {
	s := string(body)

	const marker = `\"fixtures\":[`
	i := strings.Index(s, marker)
	if i < 0 {
		return nil, errors.New("fixtures payload not found in page")
	}
	start := i + len(marker) - 1 // points at '['

	raw, ok := sliceBalancedArray(s, start)
	if !ok {
		return nil, errors.New("unbalanced fixtures array")
	}

	// The payload lives inside a JS string literal, so every quote is escaped.
	unescaped := strings.ReplaceAll(raw, `\"`, `"`)

	var fixtures []fixtureJSON
	if err := json.Unmarshal([]byte(unescaped), &fixtures); err != nil {
		return nil, err
	}
	events := make([]store.Event, 0, len(fixtures))
	for _, f := range fixtures {
		options := make([]store.EventOption, 0, len(f.Players))
		for _, p := range f.Players {
			if p.URL == "" {
				continue
			}
			options = append(options, store.EventOption{
				Label: strings.TrimSpace(p.Name),
				URL:   p.URL,
				Kind:  classifyPlayer(p.URL),
			})
		}
		if len(options) == 0 {
			continue
		}
		events = append(events, store.Event{
			Title:   fixtureTitle(f.TeamA, f.TeamB),
			Time:    strings.TrimSpace(f.Time),
			League:  strings.TrimSpace(f.CategoryName),
			Options: options,
		})
	}
	if len(events) == 0 && len(fixtures) > 0 {
		return nil, errors.New("no playable fixtures found")
	}
	return events, nil
}

func fixtureTitle(a, b string) string {
	a = strings.TrimSpace(a)
	b = strings.TrimSpace(b)
	switch {
	case a == "":
		return b
	case b == "" || strings.EqualFold(b, "live"):
		return a
	default:
		return a + " vs " + b
	}
}

func classifyPlayer(u string) store.OptionKind {
	l := strings.ToLower(u)
	if strings.Contains(l, "/hd.php") || strings.Contains(l, "/drm/") {
		return store.KindHD
	}
	return store.KindStream
}

// sliceBalancedArray returns s[start:] up to and including the matching ']',
// ignoring brackets inside JSON strings and honouring backslash escapes.
func sliceBalancedArray(s string, start int) (string, bool) {
	if start >= len(s) || s[start] != '[' {
		return "", false
	}
	depth := 0
	inStr := false
	esc := false
	for k := start; k < len(s); k++ {
		c := s[k]
		switch {
		case esc:
			esc = false
		case c == '\\':
			esc = true
		case c == '"':
			inStr = !inStr
		case !inStr && c == '[':
			depth++
		case !inStr && c == ']':
			depth--
			if depth == 0 {
				return s[start : k+1], true
			}
		}
	}
	return "", false
}
