package main

import (
	"context"
	"flag"
	"log"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"strings"
	"syscall"
	"time"

	"streaming-lab/internal/handlers"
	"streaming-lab/internal/upstream"
)

func main() {
	addr := flag.String("addr", envOrDefault("ADDR", ":"+envOrDefault("PORT", "8090")), "HTTP listen address")
	rootDir := flag.String("root", envOrDefault("ROOT_DIR", "."), "Project root (templates/ and static/)")
	homeURL := flag.String("home-url", envOrDefault("HOME_URL", upstream.DefaultHomeURL), "Upstream agenda URL")
	cacheTTL := flag.Duration("cache-ttl", envDurationOrDefault("CACHE_TTL", 60*time.Second), "In-memory TTL cache (0 disables)")
	timeout := flag.Duration("upstream-timeout", envDurationOrDefault("UPSTREAM_TIMEOUT", 15*time.Second), "Upstream HTTP timeout")
	flag.Parse()

	client := upstream.NewClient(upstream.Config{
		HomeURL:  *homeURL,
		Timeout:  *timeout,
		CacheTTL: *cacheTTL,
	})

	app, err := handlers.New(client, filepath.Join(*rootDir, "templates"))
	if err != nil {
		log.Fatalf("init handlers: %v", err)
	}

	mux := http.NewServeMux()

	staticFS := http.FileServer(http.Dir(filepath.Join(*rootDir, "static")))
	mux.Handle("GET /static/", http.StripPrefix("/static/", http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Cache-Control", "public, max-age=31536000, immutable")
		staticFS.ServeHTTP(w, r)
	})))
	mux.HandleFunc("GET /favicon.ico", func(w http.ResponseWriter, r *http.Request) {
		http.ServeFile(w, r, filepath.Join(*rootDir, "static", "favicon.svg"))
	})

	mux.HandleFunc("GET /{$}", func(w http.ResponseWriter, r *http.Request) {
		http.Redirect(w, r, "/home", http.StatusFound)
	})
	mux.HandleFunc("GET /home", app.HandleHomePage)
	mux.HandleFunc("GET /eventos", app.HandleEventosPage)
	mux.HandleFunc("GET /play", app.HandleEventosPage)
	mux.HandleFunc("GET /api/events/view", app.HandleHomeSSE)
	mux.HandleFunc("GET /api/hls", app.HandleHLSProxy)
	mux.HandleFunc("GET /api/v1/events", app.HandleAPIEvents)
	mux.HandleFunc("GET /api/v1/resolve", app.HandleAPIResolve)
	mux.HandleFunc("GET /health", func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write([]byte("ok"))
	})
	mux.HandleFunc("GET /healthz", func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write([]byte("ok"))
	})

	srv := &http.Server{
		Addr:              *addr,
		Handler:           mux,
		ReadHeaderTimeout: 5 * time.Second,
	}

	log.Printf("Streaming Lab experiment server on http://localhost%s", *addr)
	log.Printf("  home: %s", *homeURL)
	log.Printf("  cache TTL: %v", *cacheTTL)

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	go func() {
		if err := srv.ListenAndServe(); err != nil && err != http.ErrServerClosed {
			log.Fatalf("listen: %v", err)
		}
	}()

	<-ctx.Done()
	log.Printf("shutting down...")
	shutdownCtx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	if err := srv.Shutdown(shutdownCtx); err != nil {
		log.Printf("shutdown: %v", err)
	}
}

func envOrDefault(key, fallback string) string {
	if v := strings.TrimSpace(os.Getenv(key)); v != "" {
		return v
	}
	return fallback
}

func envDurationOrDefault(key string, fallback time.Duration) time.Duration {
	if v := strings.TrimSpace(os.Getenv(key)); v != "" {
		if d, err := time.ParseDuration(v); err == nil {
			return d
		}
	}
	return fallback
}
