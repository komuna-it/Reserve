package site.komuna.reserve.google.calendar.model

data class GoogleCalendarEventRequest(
    val id: String,
    val summary: String,
    val description: String,
    val start: GoogleCalendarEventDateTime,
    val end: GoogleCalendarEventDateTime,
)

data class GoogleCalendarEventDateTime(
    val dateTime: String,
    val timeZone: String,
)