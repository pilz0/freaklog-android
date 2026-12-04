package foo.pilz.freaklog.data.room.experiences

import java.time.Instant

/** Projection for the annual recap of a single consumer. */
data class WrappedEntry(val substanceName: String, val time: Instant)
