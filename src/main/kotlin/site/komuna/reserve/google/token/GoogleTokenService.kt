package site.komuna.reserve.google.token

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.util.LinkedMultiValueMap
import org.springframework.web.client.RestClient
import site.komuna.reserve.google.calendar.model.GoogleCalendarProperties
import site.komuna.reserve.google.oauth.GoogleRepository
import site.komuna.reserve.google.token.model.GoogleTokenResponse
import java.time.OffsetDateTime
import site.komuna.reserve.audit.AuditService
import site.komuna.reserve.audit.model.AuditType

@Service
class GoogleTokenService(
    private val googleRepository: GoogleRepository,
    private val properties: GoogleCalendarProperties,
    private val restClient: RestClient,
    private val auditService: AuditService,

    ) {
    companion object {
        private val logger = KotlinLogging.logger {}
        private const val TOKEN_EXPIRY_BUFFER_SECONDS = 60L
    }

    /**
     * Returns a valid access token.
     * Refreshes the token automatically when it is missing or about to expire.
     */
    @Transactional
    fun getAccessToken(): String {
        val connection = googleRepository.findByIdForUpdate(1L)
            ?: throw IllegalStateException("Google Calendar is not connected")

        val now = OffsetDateTime.now()

        val accessToken = connection.accessToken
        val expiresAt = connection.accessTokenExpiresAt

        if (
            !accessToken.isNullOrBlank() &&
            expiresAt != null &&
            expiresAt.isAfter(now.plusSeconds(TOKEN_EXPIRY_BUFFER_SECONDS))
        ) {
            return accessToken
        }

        val refreshToken = connection.refreshToken
            ?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Google Calendar is not connected")

        logger.info { "Refreshing Google access token" }

        try {
            val form = LinkedMultiValueMap<String, String>().apply {
                add("client_id", properties.clientId)
                add("client_secret", properties.clientSecret)
                add("refresh_token", refreshToken)
                add("grant_type", "refresh_token")
            }

            val response = restClient.post()
                .uri(properties.tokenUri)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(GoogleTokenResponse::class.java)
                ?: throw IllegalStateException(
                    "Google returned an empty token response"
                )

            val newAccessToken = response.accessToken
                ?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException(
                    "Google did not return an access token"
                )

            val expiresIn = response.expiresIn
                ?: throw IllegalStateException(
                    "Google did not return token expiration"
                )

            val newExpiresAt = now.plusSeconds(expiresIn)

            connection.accessToken = newAccessToken
            connection.accessTokenExpiresAt = newExpiresAt

            // Google normally does not return a new refresh token.
            // If it does, persist the rotated token.
            response.refreshToken?.let {
                connection.refreshToken = it
            }

            googleRepository.save(connection)

            auditService.log(
                type = AuditType.GOOGLE_ACCESS_TOKEN_REFRESHED,
                actor = null,
                properties = mapOf(
                    "provider" to "GOOGLE",
                    "status" to "SUCCESS",
                    "expiresAt" to newExpiresAt.toString()
                )
            )

            logger.info {
                "Google access token refreshed. Expires at $newExpiresAt"
            }

            return newAccessToken

        } catch (exception: Exception) {
            auditService.log(
                type = AuditType.GOOGLE_ACCESS_TOKEN_REFRESH_FAILED,
                actor = null,
                properties = mapOf(
                    "provider" to "GOOGLE",
                    "status" to "FAILED",
                    "errorType" to exception::class.simpleName
                )
            )

            logger.error(exception) {
                "Google access token refresh failed"
            }

            throw exception
        }
    }
}
