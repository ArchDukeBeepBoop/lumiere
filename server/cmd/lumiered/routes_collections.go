package main

import (
	"context"
	"log/slog"
	"lumiere-server/internal/background"
	"net/http"
	"path/filepath"
	"time"

	"lumiere-server/internal/api"
	"lumiere-server/internal/store"
)

// Collections and playlists. See api.ContainerHandler and
// api.CollectionSuggestHandler. It answers what to do when the private libraries change.
func registerContainers(authed *http.ServeMux, db *store.Store, items api.ItemsHandler, dataDir string, log *slog.Logger) (roomsChanged func()) {
	containers := api.ContainerHandler{
		Store: db, Items: items, Log: log,
		ImageDir: filepath.Join(api.CacheRoot, "images"),
	}
	background.Go("collection posters", func() { containers.PosterAll() })
	authed.HandleFunc("POST /Collections", containers.Create("BoxSet"))
	authed.HandleFunc("POST /Collections/{id}/Items", containers.Add)
	authed.HandleFunc("DELETE /Collections/{id}/Items", containers.Remove)
	authed.HandleFunc("POST /Playlists", containers.Create("Playlist"))
	authed.HandleFunc("GET /Playlists/{id}/Items", containers.PlaylistItems)
	authed.HandleFunc("POST /Playlists/{id}/Items", containers.Add)
	authed.HandleFunc("DELETE /Playlists/{id}/Items", containers.Remove)
	authed.HandleFunc("DELETE /Items", containers.DeleteItems)
	authed.HandleFunc("GET /Persons", items.Persons)
	authed.HandleFunc("GET /Lumiere/Overview", items.Overview)
	suggest := api.CollectionSuggestHandler{Store: db, DataDir: dataDir, Log: log}
	// Once, a few minutes after start: TMDB's posters for titles wearing
	// AniList's. See api.PostersToTMDBOnce.
	background.Go("posters to tmdb", func() {
		time.Sleep(3 * time.Minute)
		ctx, cancel := context.WithTimeout(context.Background(), 90*time.Minute)
		defer cancel()
		suggest.PostersToTMDBOnce(ctx)
	})
	authed.HandleFunc("GET /Lumiere/Collections/Suggestions", suggest.Suggestions)
	authed.HandleFunc("POST /Lumiere/Collections/{id}/MergeInto/{target}", containers.Merge)
	authed.HandleFunc("GET /Lumiere/Collections/NextUp", containers.SeriesNext)
	authed.HandleFunc("GET /Lumiere/Collections/NextAfter/{id}", containers.NextAfter)
	authed.HandleFunc("GET /Lumiere/Items/{id}/Collections", containers.CollectionsOf)
	authed.HandleFunc("GET /Lumiere/WatchOrder/{id}", containers.WatchOrder)
	authed.HandleFunc("PUT /Lumiere/WatchOrder/{id}", containers.SetWatchOrder)
	authed.HandleFunc("POST /Lumiere/Collections/Fill", suggest.Fill)
	authed.HandleFunc("GET /Lumiere/Collections/SeriesSearch", suggest.SeriesSearch)
	authed.HandleFunc("POST /Lumiere/Collections/{id}/Series/{tmdb}", suggest.SetSeries)
	authed.HandleFunc("POST /Lumiere/Collections/{id}/Scan", suggest.Scan)
	authed.HandleFunc("GET /Lumiere/Collections/Discover", suggest.Discover)
	authed.HandleFunc("POST /Lumiere/SeriesCollections/{tmdb}", suggest.CreateFromSeries)
	authed.HandleFunc("POST /Lumiere/Collections/Auto", suggest.Auto)
	authed.HandleFunc("GET /Lumiere/Collections/Themes", suggest.Themes)
	authed.HandleFunc("POST /Lumiere/Collections/Themes", suggest.SetThemes)
	authed.HandleFunc("POST /Lumiere/Collections/Themes/Run", suggest.RunThemes)
	// The storage page. See api/stats.go.
	authed.HandleFunc("GET /Lumiere/Stats", suggest.Stats)
	authed.HandleFunc("GET /Lumiere/Smaller", suggest.Smaller)
	// What is trending, popular and well rated, and the rest a library is
	// filtered by. See api/standings.go and api/facts.go.
	standings := &api.StandingsHandler{Store: db, DataDir: dataDir, Identity: items.Identity, Log: log}
	background.Go("standings", standings.Keep)
	authed.HandleFunc("GET /Lumiere/Facts", standings.Facts)
	authed.HandleFunc("GET /Lumiere/Libraries/{id}/Titles", standings.Titles)
	authed.HandleFunc("GET /Lumiere/Libraries/{id}/Choices", standings.Choices)
	// Anime franchises from AniList. See api/collection_anilist.go.
	authed.HandleFunc("GET /Lumiere/Collections/AniList", suggest.AniListStatus)
	authed.HandleFunc("POST /Lumiere/Collections/AniList", suggest.SetAniListLibraries)
	authed.HandleFunc("POST /Lumiere/Collections/AniList/Run", suggest.RunAniList)
	authed.HandleFunc("POST /Lumiere/Collections/AniList/Names", suggest.SetFranchiseNames)
	authed.HandleFunc("GET /Lumiere/CollectionShelves/{id}", suggest.CollectionShelves)
	// Which site's poster wins for a title matched on both. See api/poster_preference.go.
	authed.HandleFunc("GET /Lumiere/Metadata/PosterPreference", suggest.PosterPreference)
	authed.HandleFunc("POST /Lumiere/Metadata/PosterPreference", suggest.SetPosterPreference)
	authed.HandleFunc("GET /Lumiere/Metadata/PosterSources", suggest.PosterSources)
	// Smart collections: rules kept current. See api/smart_collections.go.
	authed.HandleFunc("GET /Lumiere/SmartCollections", suggest.SmartList)
	authed.HandleFunc("POST /Lumiere/SmartCollections", suggest.SmartSave)
	authed.HandleFunc("POST /Lumiere/SmartCollections/Preview", suggest.SmartPreview)
	authed.HandleFunc("GET /Lumiere/SmartCollections/Ideas", suggest.SmartIdeas)
	authed.HandleFunc("POST /Lumiere/Playlists/Import", suggest.ImportPlaylist)
	authed.HandleFunc("GET /Lumiere/Playlists", suggest.RoomPlaylists)
	authed.HandleFunc("GET /Lumiere/SmartCollections/Choices", suggest.SmartChoices)
	suggest.KeepFresh()
	suggest.KeepSmartFresh()
	return suggest.RoomsChanged
}
