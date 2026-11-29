package site.komuna.reserve.google.oauth.model

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.OffsetDateTime

@Entity
@Table(name = "google_connection")
class GoogleConnectionEntity(
    @field:Id
    var id: Long = 1L,

    @field:Column(name = "refresh_token", columnDefinition = "TEXT")
    var refreshToken: String? = null,

    @field:Column(name = "access_token", columnDefinition = "TEXT")
    var accessToken: String? = null,

    @field:Column(name = "access_token_expires_at")
    var accessTokenExpiresAt: OffsetDateTime? = null,

    @field:Column(name = "oauth_state")
    var oauthState: String? = null,

    @field:Column(name = "state_created_at")
    var stateCreatedAt: OffsetDateTime? = null,

    @field:Column(name = "connected_at")
    var connectedAt: OffsetDateTime? = null,
)