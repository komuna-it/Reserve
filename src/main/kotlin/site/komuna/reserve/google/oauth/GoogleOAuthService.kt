package site.komuna.reserve.google.oauth

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import org.springframework.web.util.UriComponentsBuilder
import site.komuna.reserve.google.oauth.GoogleRepository
import site.komuna.reserve.google.calendar.model.GoogleCalendarProperties
import site.komuna.reserve.google.oauth.model.GoogleConnectionEntity
import site.komuna.reserve.google.token.model.GoogleTokenResponse
import java.time.OffsetDateTime
import java.util.UUID

@Service
class GoogleOAuthService(
    private val googleRepository: GoogleRepository,
    private val properties: GoogleCalendarProperties,
    private val restClient: RestClient,
) {
    companion object {
        private val logger = KotlinLogging.logger {}
    }

    @Transactional
    fun connect(): String {
        val state = UUID.randomUUID().toString()

        val connection = googleRepository.findById(1L)
            .orElseGet { GoogleConnectionEntity() }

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

    @Transactional
    fun handleCallback(code: String, state: String) {
        val connection = googleRepository.findByIdForUpdate(1L)
            ?: throw IllegalStateException("Google connection not initialized")

        require(connection.oauthState == state && !state.isBlank()) {
            "Invalid Google OAuth state"
        }

        require(
            connection.stateCreatedAt != null &&
                    connection.stateCreatedAt!!.isAfter(OffsetDateTime.now().minusMinutes(10))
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

        val refreshToken = tokenResponse.refreshToken
            ?: connection.refreshToken
            ?: throw IllegalStateException(
                "Google did not return a refresh token. Revoke the app's access in Google Account settings and try again."
            )

        connection.refreshToken = refreshToken
        connection.accessToken = tokenResponse.accessToken
        connection.accessTokenExpiresAt = tokenResponse.expiresIn
            ?.let { OffsetDateTime.now().plusSeconds(it) }

        connection.connectedAt = OffsetDateTime.now()
        connection.oauthState = null
        connection.stateCreatedAt = null

        googleRepository.save(connection)

        logger.info { "Google Calendar account connected successfully" }
    }

    @Transactional
    fun disconnect() {
        val connection = googleRepository.findByIdForUpdate(1L) ?: return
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
                logger.warn(exception) {
                    "Could not revoke Google token. Local disconnection will continue."
                }
            }
        }

        connection.refreshToken = null
        connection.accessToken = null
        connection.accessTokenExpiresAt = null
        connection.connectedAt = null
        connection.oauthState = null
        connection.stateCreatedAt = null

        googleRepository.save(connection)

        logger.info { "Google Calendar account disconnected" }
    }

    @Transactional(readOnly = true)
    fun isConnected(): Boolean =
        googleRepository.findById(1L)
            .map { !it.refreshToken.isNullOrBlank() }
            .orElse(false)
}