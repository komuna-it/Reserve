package site.komuna.reserve.google.token.model

import com.fasterxml.jackson.annotation.JsonProperty

data class GoogleTokenResponse(
    @JsonProperty("access_token")
    val accessToken: String? = null,

    @JsonProperty("expires_in")
    val expiresIn: Long? = null,

    @JsonProperty("refresh_token")
    val refreshToken: String? = null,

    @JsonProperty("token_type")
    val tokenType: String? = null,

    val scope: String? = null,
)