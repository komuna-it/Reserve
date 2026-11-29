package site.komuna.reserve.google

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import org.springframework.web.util.UriComponentsBuilder
import site.komuna.reserve.google.GoogleCalendarProperties
import site.komuna.reserve.google.GoogleConnectionEntity
import site.komuna.reserve.google.GoogleRepository
import java.time.OffsetDateTime
import java.util.UUID

@Service
class GoogleService(
    private val googleRepository: GoogleRepository,
    private val properties: GoogleCalendarProperties,
    private val restClient: RestClient,
) {
    companion object {
        private val logger = KotlinLogging.logger {}
    }
    /**
     * Generates Google OAuth URL and stores a one-time state value.
     */
    @Transactional
    fun connect(): String {
        val state = UUID.randomUUID().toString()

        val connection = getOrCreateConnection()
        connection.oauthState = state
        connection.stateCreatedAt = OffsetDateTime.now()

        googleRepository.save(connection)

        return UriComponentsBuilder
            .fromUriString(properties.authorizationUri)
            .queryParam("client_id", properties.clientId)
            .queryParam("redirect_uri", properties.redirectUri)
            .queryParam("response_type", "code")
            .queryParam("scope", properties.scope)
            .queryParam("access_type", "offline")
            .queryParam("prompt", "consent select_account")
            .queryParam("state", state)
            .build()
            .encode()
            .toUriString()
    }

    /**
     * Validates OAuth state, exchanges authorization code for tokens
     * and stores the refresh token.
     */
    @Transactional
    fun handleCallback(code: String, state: String) {
        val connection = googleRepository.findById(1L)
            .orElseThrow { IllegalStateException("Google connection not initialized") }

        val storedState = connection.oauthState
        val stateCreatedAt = connection.stateCreatedAt

        require(!storedState.isNullOrBlank() && storedState == state) {
            "Invalid Google OAuth state"
        }

        require(stateCreatedAt != null &&
                stateCreatedAt.isAfter(OffsetDateTime.now().minusMinutes(10))
        ) {
            "Google OAuth state has expired"
        }

        val form = LinkedMultiValueMap<String, String>().apply {
            add("code", code)
            add("client_id", properties.clientId)
            add("client_secret", properties.clientSecret)
            add("redirect_uri", properties.redirectUri)
            add("grant_type", "authorization_code")
        }

        val tokenResponse = restClient.post()
            .uri(properties.tokenUri)
            .contentType(MediaType.APPLICATION_FORM_URLENCODED)
            .body(form)
            .retrieve()
            .body(GoogleTokenResponse::class.java)
            ?: throw IllegalStateException("Google returned an empty token response")

        // Google may omit refresh_token if the user has already authorized the app.
        // In that case, retain the previously stored token.
        val refreshToken = tokenResponse.refreshToken
            ?: connection.refreshToken
            ?: throw IllegalStateException(
                "Google did not return a refresh token. Revoke the app's access in Google Account settings and try again."
            )

        connection.refreshToken = refreshToken
        connection.connectedAt = OffsetDateTime.now()

        // State is single-use.
        connection.oauthState = null
        connection.stateCreatedAt = null

        googleRepository.save(connection)
    }

    /**
     * Revokes Google's token and removes the local connection.
     */
    @Transactional
    fun disconnect() {
        val connection = googleRepository.findById(1L).orElse(null) ?: return
        val refreshToken = connection.refreshToken

        if (!refreshToken.isNullOrBlank()) {
            try {
                val form = LinkedMultiValueMap<String, String>().apply {
                    add("token", refreshToken)
                }

                restClient.post()
                    .uri(properties.revokeUri)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .toBodilessEntity()
            } catch (exception: Exception) {
                // Local disconnection should still happen if Google's revoke
                // endpoint is temporarily unavailable.
                // Log the exception here, but never log the token itself.
            }
        }

        connection.refreshToken = null
        connection.connectedAt = null
        connection.oauthState = null
        connection.stateCreatedAt = null

        googleRepository.save(connection)
    }

    @Transactional(readOnly = true)
    fun isConnected(): Boolean =
        googleRepository.findById(1L)
            .map { !it.refreshToken.isNullOrBlank() }
            .orElse(false)

    private fun getOrCreateConnection(): GoogleConnectionEntity =
        googleRepository.findById(1L)
            .orElseGet { GoogleConnectionEntity() }
}

data class GoogleTokenResponse(
    @com.fasterxml.jackson.annotation.JsonProperty("access_token")
    val accessToken: String? = null,

    @com.fasterxml.jackson.annotation.JsonProperty("expires_in")
    val expiresIn: Long? = null,

    @com.fasterxml.jackson.annotation.JsonProperty("refresh_token")
    val refreshToken: String? = null,

    @com.fasterxml.jackson.annotation.JsonProperty("token_type")
    val tokenType: String? = null,

    val scope: String? = null,
)