package com.nuvio.app.features.streams

import kotlin.test.*

/** The name rules that let a real torrent file through; the deliberate rejections are in StreamSourceVerificationTest. */
class StreamContentMatchTest {
    private val show = StreamVerificationContext("series", "tt1234567:1:3", listOf("Example Show"), season = 1, episode = 3)
    private val movie = StreamVerificationContext("movie", "tt0000001", listOf("Example Movie"), 2015)

    @Test fun `season pack file without the title takes it from a folder`() {
        assertTrue(matchesVerifiedContent("Example Show S01 1080p/S01E03.mkv", show))
        assertTrue(matchesVerifiedContent("Example.Show.Season.1/Example - 1x03.mkv", show))
        assertTrue(matchesVerifiedContent("Example Show\\Season 1\\S01E03 - Pilot.mkv", show))
        assertTrue(matchesVerifiedContent("Example Show (2020)/Season 1/03 - Pilot.mkv", show))
        assertTrue(matchesVerifiedContent("Example.Show.S01E03.1080p/video.mkv", show)) // The folder of one episode.
        // The episode is still the file's own.
        assertFalse(matchesVerifiedContent("Example Show S01 1080p/S01E04.mkv", show))
        assertFalse(matchesVerifiedContent("Example Show S01 1080p/S02E03.mkv", show))
        assertFalse(matchesVerifiedContent("Example Show/Season 2/03 - Pilot.mkv", show))
        assertFalse(matchesVerifiedContent("Example Show/Season 1/04 - Next.mkv", show))
        assertFalse(matchesVerifiedContent("Example Show S01 1080p/Extras/Interview.mkv", show))
        assertFalse(matchesVerifiedContent("Example.Show.S01E01-E10.1080p/video.mkv", show)) // A pack folder is not an episode.
        assertFalse(matchesVerifiedContent("Example.Show.S01E03.1080p/Example.Show.S01E04.mkv", show))
        // No folder names the show.
        assertFalse(matchesVerifiedContent("Another Show S01/S01E03.mkv", show))
        assertFalse(matchesVerifiedContent("S01E03.mkv", show))
        // An unverified row is decided on its own text.
        assertFalse(matchesVerifiedContent("Example Show S01 1080p/S01E03.mkv", show, exactYear = true))
        assertTrue(matchesVerifiedContent("Example Show S01 1080p/Example.Show.S01E03.mkv", show, exactYear = true))
    }

    @Test fun `movie file without the title takes title and year from a folder`() {
        assertTrue(matchesVerifiedContent("Example Movie (2015)/video.mkv", movie))
        assertTrue(matchesVerifiedContent("Example.Movie.2015.1080p.BluRay/emv-1080p.mkv", movie))
        assertTrue(matchesVerifiedContent("Pack/Example Movie 2016 Remastered/feature.2016.mkv", movie)) // +/-1 year.
        assertFalse(matchesVerifiedContent("Example Movie/video.mkv", movie)) // The folder must state the year.
        // A folder of several films does not say which file is the requested one.
        assertFalse(matchesVerifiedContent("Example Movie Trilogy (2015-2019)/Part II.mkv", movie))
        assertFalse(matchesVerifiedContent("Example Movie 2015 2017 2019/Part II.mkv", movie))
        assertFalse(matchesVerifiedContent("Example Movie Trilogy 2015/Part II.mkv", movie))
        assertFalse(matchesVerifiedContent("Example Movie (2010)/video.mkv", movie))
        assertFalse(matchesVerifiedContent("Example Movie (2015)/sample.mkv", movie))
        assertFalse(matchesVerifiedContent("Example Movie (2015)/Example Movie trailer.mkv", movie))
        assertFalse(matchesVerifiedContent("Example Movie (2015)/Other.Film.1999.mkv", movie))
        assertFalse(matchesVerifiedContent("Example Movie Collection 2015-2019/Part 1.mkv", movie))
        assertFalse(matchesVerifiedContent("Example Movie Season 1 (2015)/Episode 1.mkv", movie))
        assertFalse(matchesVerifiedContent("Example Movie (2015)/S01E01.mkv", movie))
        assertFalse(matchesVerifiedContent("Other Movie (2015)/video.mkv", movie))
        assertFalse(matchesVerifiedContent("Example Movie (2015)/video.mkv", movie, exactYear = true))
        assertFalse(matchesVerifiedContent("Example Movie (2015)/video.mkv", movie.copy(year = null)))
        // A title in the file name itself still decides alone.
        assertFalse(matchesVerifiedContent("Example Movie (2015)/Example Movie 2 (2018).mkv", movie))
        assertTrue(matchesVerifiedContent("Example Movie Collection/Example.Movie.2015.mkv", movie))
    }

    @Test fun `apostrophes and ampersands do not decide a title`() {
        val schindler = StreamVerificationContext("movie", "tt0108052", listOf("Schindler's List"), 1993)
        assertTrue(matchesVerifiedContent("Schindlers.List.1993.1080p.BluRay.mkv", schindler))
        assertTrue(matchesVerifiedContent("Schindler.s.List.1993.mkv", schindler))
        assertTrue(matchesVerifiedContent("Schindler's List (1993).mkv", schindler))
        assertTrue(matchesVerifiedContent("Schindler’s List (1993).mkv", schindler))
        assertTrue(matchesVerifiedContent("Schindlers.List.1993.mkv", schindler, exactYear = true))
        assertFalse(matchesVerifiedContent("Schindler.List.1993.mkv", schindler))
        assertFalse(matchesVerifiedContent("Schindlers.Lists.1993.mkv", schindler))
        assertFalse(matchesVerifiedContent("Schindlers.List.2018.Documentary.mkv", schindler))
        // The other way round: the catalogue writes it without, the file with.
        val oceans = StreamVerificationContext("movie", "tt0240772", listOf("Oceans Eleven"), 2001)
        assertTrue(matchesVerifiedContent("Ocean's.Eleven.2001.1080p.mkv", oceans))
        assertTrue(matchesVerifiedContent("Oceans.Eleven.2001.1080p.mkv", oceans))

        val fast = StreamVerificationContext("movie", "tt1013752", listOf("Fast & Furious"), 2009)
        assertTrue(matchesVerifiedContent("Fast.and.Furious.2009.1080p.mkv", fast))
        assertTrue(matchesVerifiedContent("Fast.&.Furious.2009.1080p.mkv", fast))
        assertTrue(matchesVerifiedContent("Fast.Furious.2009.1080p.mkv", fast))
        assertFalse(matchesVerifiedContent("Fast.Five.2011.1080p.mkv", fast))
        val pride = StreamVerificationContext("movie", "tt0414387", listOf("Pride and Prejudice"), 2005)
        assertTrue(matchesVerifiedContent("Pride.&.Prejudice.2005.mkv", pride))
        assertTrue(matchesVerifiedContent("Pride.Prejudice.2005.mkv", pride))
        assertFalse(matchesVerifiedContent("Pride.2014.mkv", pride))
        val robots = StreamVerificationContext("series", "tt9561862:1:2", listOf("Love, Death & Robots"), season = 1, episode = 2)
        assertTrue(matchesVerifiedContent("Love.Death.and.Robots.S01E02.1080p.mkv", robots))
        assertTrue(matchesVerifiedContent("Love.Death.Robots.S01E02.1080p.mkv", robots))
        assertFalse(matchesVerifiedContent("Love.and.Robots.S01E02.1080p.mkv", robots))
    }

    @Test fun `a combined file matches every episode it states and a whole-season file none`() {
        val first = show.copy(episode = 1)
        val second = show.copy(episode = 2)
        for (name in listOf("Example.Show.S01E01E02.1080p.mkv", "Example.Show.S01E01-E02.1080p.mkv",
            "Example.Show.S01E01-02.1080p.mkv", "Example Show S01E01 - E02.mkv", "Example.Show.1x01-02.mkv")) {
            assertTrue(matchesVerifiedContent(name, first), name)
            assertTrue(matchesVerifiedContent(name, second), name)
            assertFalse(matchesVerifiedContent(name, show), name)
            assertEquals(2, combinedEpisodeCount(name), name)
        }
        assertTrue(matchesVerifiedContent("Example.Show.S01E01-E04.mkv", show))
        assertEquals(4, combinedEpisodeCount("Pack/Example.Show.S01E01-E04.mkv"))
        assertTrue(matchesVerifiedContent("Example.Show.S01E02E03E04.mkv", show))
        assertEquals(3, combinedEpisodeCount("Example.Show.S01E02E03E04.mkv"))
        assertFalse(matchesVerifiedContent("Example.Show.S02E02E03.mkv", show))
        // Wider than four episodes: a pack or a whole season in one file, not any one episode.
        for (episode in listOf(1, 3, 5, 24)) {
            assertFalse(matchesVerifiedContent("Example.Show.S01E01-E24.mkv", show.copy(episode = episode)), "episode $episode")
        }
        assertFalse(matchesVerifiedContent("Example.Show.S01E01-E05.mkv", show))
        // A release label after the episode is not a second episode.
        for (name in listOf("Example.Show.S01E03-720p.mkv", "Example.Show.S01E03-1080p.mkv", "Example Show S01E03 - 480p.mkv",
            "Example.Show.S01E03-GROUP.mkv", "Example.Show.S01E03.E-AC3.5.1.mkv", "Example.Show.S01E03-5.1.mkv", "Example.Show.1x03-720p.mkv")) {
            assertTrue(matchesVerifiedContent(name, show), name)
            assertFalse(matchesVerifiedContent(name, show.copy(episode = 4)), name)
            assertEquals(1, combinedEpisodeCount(name), name)
        }
        assertEquals(1, combinedEpisodeCount("Example Movie (2015).mkv"))
    }

    @Test fun `bare episode numbers need the season or the running number`() {
        // Season 1: the number right after the title is the episode.
        val seventh = show.copy(episode = 7)
        assertTrue(matchesVerifiedContent("[Group] Example Show - 07 [1080p].mkv", seventh))
        assertTrue(matchesVerifiedContent("[Group] Example Show - 07v2 (1080p) [ABCD1234].mkv", seventh))
        assertTrue(matchesVerifiedContent("Example Show (2020) - 07.mkv", seventh))
        assertTrue(matchesVerifiedContent("Example.Show.E07.1080p.mkv", seventh))
        assertTrue(matchesVerifiedContent("Example Show (2020)/07.mkv", seventh))
        assertFalse(matchesVerifiedContent("[Group] Example Show - 08 [1080p].mkv", seventh))
        assertFalse(matchesVerifiedContent("[Group] Example Show - 7 [1080p].mkv", seventh)) // Two digits at least.
        assertFalse(matchesVerifiedContent("Example Show 1080p.mkv", seventh))
        assertFalse(matchesVerifiedContent("Example Show (2020)/08.mkv", seventh))
        // Another show, or a sequel, that only starts with the title.
        assertFalse(matchesVerifiedContent("[Group] Example Show Z - 07 [1080p].mkv", seventh))
        assertFalse(matchesVerifiedContent("[Group] Example Show 2 - 07 [1080p].mkv", seventh))
        // Not for an unverified row: a provider label is not a file name.
        assertFalse(matchesVerifiedContent("[Group] Example Show - 07 [1080p].mkv", seventh, exactYear = true))
        // A title that opens with a number is not read as the episode.
        val nineOneOne = StreamVerificationContext("series", "tt7235466:1:9", listOf("9-1-1"), season = 1, episode = 9)
        assertFalse(matchesVerifiedContent("9-1-1 - 07.mkv", nineOneOne))
        assertTrue(matchesVerifiedContent("9-1-1 - 07.mkv", nineOneOne.copy(episode = 7)))

        // A later season is not guessed from a bare number ...
        val later = show.copy(season = 2, episode = 5)
        assertFalse(matchesVerifiedContent("[Group] Example Show - 05 [1080p].mkv", later))
        assertFalse(matchesVerifiedContent("[Group] Example Show - 30 [1080p].mkv", later))
        assertFalse(matchesVerifiedContent("Example Show (2020)/05.mkv", later))
        // ... unless the name or a folder states that season ...
        assertTrue(matchesVerifiedContent("[Group] Example Show S2 - 05 [1080p].mkv", later))
        assertTrue(matchesVerifiedContent("[Group] Example Show Season 2 - 05 [1080p].mkv", later))
        assertTrue(matchesVerifiedContent("Example Show/Season 2/Example Show - 05.mkv", later))
        assertTrue(matchesVerifiedContent("Example Show/Season 2/05 - Title.mkv", later))
        assertFalse(matchesVerifiedContent("[Group] Example Show S3 - 05 [1080p].mkv", later))
        assertFalse(matchesVerifiedContent("Example Show/Season 1/Example Show - 05.mkv", later))
        // ... or the running number is known (season 1 has 25 episodes).
        val running = later.copy(absoluteEpisode = 30)
        assertTrue(matchesVerifiedContent("[Group] Example Show - 30 [1080p].mkv", running))
        assertTrue(matchesVerifiedContent("[Group] Example Show - 030 [1080p].mkv", running))
        assertTrue(matchesVerifiedContent("Example Show/Season 2/Example Show - 30.mkv", running))
        assertFalse(matchesVerifiedContent("[Group] Example Show - 05 [1080p].mkv", running))
        assertFalse(matchesVerifiedContent("[Group] Example Show - 31 [1080p].mkv", running))
        // An SxxEyy token always decides before a bare number.
        assertFalse(matchesVerifiedContent("[Group] Example Show - 30 - S02E06.mkv", running))
        assertTrue(matchesVerifiedContent("[Group] Example Show - 31 - S02E05.mkv", running))
    }

    @Test fun `duration is strict for a direct source and roomy for a torrent file matched by name`() {
        fun direct(seconds: Double?, runtime: Int? = 100) = verifiedDurationMatches(seconds, runtime, isTorrentFile = false)
        assertTrue(direct(6000.0))
        assertTrue(direct(4900.0))
        assertTrue(direct(7100.0))
        assertFalse(direct(4700.0))
        assertFalse(direct(7300.0))
        assertFalse(direct(null))
        assertTrue(direct(null, runtime = null))
        assertTrue(direct(60.0, runtime = null))

        fun film(seconds: Double?, runtime: Int? = 100) = verifiedDurationMatches(seconds, runtime, isTorrentFile = true)
        assertTrue(film(6000.0))
        assertTrue(film(4300.0)) // 0.7x and up.
        assertTrue(film(8900.0)) // An extended cut, up to 1.5x.
        assertFalse(film(4100.0))
        assertFalse(film(9100.0))
        assertFalse(film(120.0)) // A sample.
        // Neither an unknown duration nor an unknown runtime rejects a file that matched by name.
        assertTrue(film(null))
        assertTrue(film(0.0))
        assertTrue(film(120.0, runtime = null))
        assertTrue(film(120.0, runtime = 0))

        fun episode(seconds: Double?, covered: Int = 1, runtime: Int? = 60) =
            verifiedDurationMatches(seconds, runtime, isTorrentFile = true, isEpisode = true, episodesCovered = covered)
        assertTrue(episode(2520.0)) // A "60 min" show that runs 42.
        assertTrue(episode(1900.0))
        assertFalse(episode(1700.0))
        assertTrue(episode(10_700.0)) // A double-length finale, up to 3x.
        assertFalse(episode(10_900.0))
        assertTrue(episode(null))
        // A combined file: 1.5x per episode it states, never less than the single-episode room.
        assertTrue(episode(7200.0, covered = 2))
        assertFalse(episode(14_400.0, covered = 2))
        assertTrue(episode(14_400.0, covered = 4))
        assertTrue(episode(21_500.0, covered = 4))
        assertFalse(episode(21_700.0, covered = 4))
        assertFalse(episode(1700.0, covered = 4))
    }
}
