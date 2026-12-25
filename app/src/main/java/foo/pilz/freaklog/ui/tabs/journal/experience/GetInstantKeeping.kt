package foo.pilz.freaklog.ui.tabs.journal.experience

import foo.pilz.freaklog.ui.utils.getInstant
import foo.pilz.freaklog.ui.utils.getLocalDateTime
import java.time.Instant
import java.time.LocalDateTime

/**
 * The picked time as an [Instant], or [original] itself while the user left the time alone. When
 * clocks go back an hour repeats, and a local time in it always resolves to the first pass, so
 * editing only the note would move an entry from the second pass by an hour.
 */
internal fun LocalDateTime.getInstantKeeping(original: Instant?): Instant =
    original?.takeIf { it.getLocalDateTime() == this } ?: getInstant()
