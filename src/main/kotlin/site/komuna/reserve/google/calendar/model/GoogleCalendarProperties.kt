package site.komuna.reserve.google.calendar.model


import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "google.calendar")
data class GoogleCalendarProperties(
    val clientId: String,
    val clientSecret: String,
    val redirectUri: String,
    val frontendUrl: String,
    val authorizationUri: String,
    val tokenUri: String,
    val eventsUri: String,
    val scope: String,
    val timeZone: String,
    val revokeUri: String,
)