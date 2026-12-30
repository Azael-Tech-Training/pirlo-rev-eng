package store

import "time"

// FetchMeta describes where and when a snapshot was fetched.
type FetchMeta struct {
	SourceURL  string
	FetchedAt  time.Time
	DurationMs int64
	CacheHit   bool
}

// OptionKind classifies a playable option.
type OptionKind string

const (
	KindStream OptionKind = "stream"
	KindHD     OptionKind = "hd"
)

// EventOption is one playable feed for an event.
type EventOption struct {
	Label string
	URL   string
	Kind  OptionKind
}

// Event is one fixture from the tarjetaroja agenda.
type Event struct {
	Title   string
	Time    string
	League  string
	Options []EventOption
}

// EventsSnapshot is the parsed agenda.
type EventsSnapshot struct {
	Events []Event
	Meta   FetchMeta
}

// OptionCount returns the total number of playable options across all events.
func (s *EventsSnapshot) OptionCount() int {
	n := 0
	for _, e := range s.Events {
		n += len(e.Options)
	}
	return n
}
