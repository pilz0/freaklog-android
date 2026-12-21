package foo.pilz.freaklog.data.room.experiences

import java.time.Instant

data class IngestionNameAndTime(
    val substanceName: String,
    val time: Instant,
)
