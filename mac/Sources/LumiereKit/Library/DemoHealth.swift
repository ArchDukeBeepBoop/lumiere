import Foundation

public extension LibraryHealthIssue {
    /// Library Health for the demo library: one of each finding with a fix,
    /// so the walkthrough has every row and button to show.
    static var demo: [LibraryHealthIssue] {
        let json = #"""
        [
         {"Kind": "DuplicateCollections", "Count": 1, "Since": 0, "Samples": [
           {"ID": "col-dup", "Name": "Starlight Collection", "Path": "",
            "Parts": [{"ID": "col-1", "Name": "Starlight"}]}]},
         {"Kind": "DuplicateFilms", "Count": 1, "Samples": [
           {"ID": "movie-3", "Name": "The Long Quiet (2019)", "Path": "/Demo/Films/The Long Quiet",
            "Parts": [{"ID": "movie-3", "Name": "2160p HEVC HDR10 · 18.2 GB · 3 audio · 12 subtitles — The Long Quiet (2019).mkv"},
                      {"ID": "movie-3b", "Name": "1080p H.264 · 4.1 GB · 1 audio · 2 subtitles — The Long Quiet (2019) 1080p.mp4"}]}]},
         {"Kind": "DuplicateEpisodes", "Count": 2, "Samples": [
           {"ID": "ep-1a", "Name": "Marble Hall — S01E01 The Long Gallery", "Path": "/Demo/Shows/Marble Hall/BD/01.mkv", "Parts": [
             {"ID": "ep-1a", "Name": "1080p HEVC · 1.4 GB — Marble Hall - 01 (BD).mkv", "File": {"Folder": "/Demo/Shows/Marble Hall/BD", "File": "Marble Hall - 01 (BD).mkv",
              "Size": 1420000000, "Seconds": 1451, "Height": 1080, "Codec": "hevc", "Range": "SDR", "BitRate": 7800000, "Added": "2026-11-02",
              "Audio": [{"Language": "ja", "Channels": 2}, {"Language": "en", "Channels": 6}], "Subtitles": ["en", "fr"]}},
             {"ID": "ep-1b", "Name": "720p H.264 · 0.3 GB — Marble.Hall.S01E01.mkv", "File": {"Folder": "/Demo/Shows/Marble Hall/Season 1", "File": "Marble.Hall.S01E01.mkv",
              "Size": 310000000, "Seconds": 1438, "Height": 720, "Codec": "h264", "Range": "SDR", "BitRate": 1700000, "Added": "2026-03-19",
              "Audio": [{"Language": "ja", "Channels": 2}], "Subtitles": ["en"]}}]},
           {"ID": "ep-2a", "Name": "Marble Hall — S01E02 Candlelight", "Path": "/Demo/Shows/Marble Hall/BD/02.mkv", "Parts": [
             {"ID": "ep-2a", "Name": "1080p HEVC · 1.3 GB — Marble Hall - 02 (BD).mkv", "File": {"Folder": "/Demo/Shows/Marble Hall/BD", "File": "Marble Hall - 02 (BD).mkv",
              "Size": 1310000000, "Seconds": 1450, "Height": 1080, "Codec": "hevc", "Range": "SDR", "BitRate": 7200000, "Added": "2026-11-02",
              "Audio": [{"Language": "ja", "Channels": 2}, {"Language": "en", "Channels": 6}], "Subtitles": ["en", "fr"]}},
             {"ID": "ep-2b", "Name": "720p H.264 · 0.3 GB — Marble.Hall.S01E02.mkv", "File": {"Folder": "/Demo/Shows/Marble Hall/Season 1", "File": "Marble.Hall.S01E02.mkv",
              "Size": 300000000, "Seconds": 1437, "Height": 720, "Codec": "h264", "Range": "SDR", "BitRate": 1690000, "Added": "2026-03-19",
              "Audio": [{"Language": "ja", "Channels": 2}], "Subtitles": ["en"]}}]}]},
         {"Kind": "MismatchedShows", "Count": 1, "Samples": [{"ID": "series-2", "Name": "Harbour Lights", "Path": ""}]},
         {"Kind": "EmptyCollections", "Count": 1, "Samples": [{"ID": "col-empty", "Name": "Northern Trilogy", "Path": ""}]},
         {"Kind": "UnnamedEpisodes", "Count": 3, "Since": 1, "Samples": [
           {"ID": "ep-x", "Name": "Harbour Lights - 1x04 - The Tide Turns", "Path": ""}]},
         {"Kind": "Incomplete", "Count": 1, "Samples": [
           {"ID": "movie-5", "Name": "Paper Lanterns", "Path": "/Demo/Films/Paper Lanterns/Paper Lanterns.mkv", "Why": "cut"}]},
         {"Kind": "MisfiledEpisodes", "Count": 1, "Samples": [
           {"ID": "ep-y", "Name": "Marble Hall — S01E06 sits in the season 2 folder among season 2 files", "Path": "/Demo/Shows/Marble Hall/Season 2/Marble Hall - S01E06.mkv"}]},
         {"Kind": "MissingArtwork", "Count": 0, "Samples": []}, {"Kind": "Unreadable", "Count": 0, "Samples": []},
         {"Kind": "EmptySeries", "Count": 0, "Samples": []}, {"Kind": "LibraryShrank", "Count": 0, "Samples": []},
         {"Kind": "BackupUnusable", "Count": 0, "Samples": []}, {"Kind": "DuplicateCopies", "Count": 0, "Samples": []},
         {"Kind": "MissingEpisodes", "Count": 4, "Samples": [
           {"ID": "series-1", "Name": "Marble Hall — 4 missing: season 2: 5, 7–9 missing", "Path": "",
            "Parts": [{"ID": "s2", "Name": "season 2: 5, 7–9 missing"}]}]}
        ]
        """#
        return (try? JSONDecoder().decode([LibraryHealthIssue].self, from: Data(json.utf8))) ?? []
    }
}
