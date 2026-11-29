package site.komuna.reserve.google

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import site.komuna.reserve.google.calendar.model.GoogleCalendarProperties
import site.komuna.reserve.google.oauth.GoogleOAuthService
import site.komuna.reserve.google.oauth.model.GoogleConnectResponse
import java.net.URI
import site.komuna.reserve.audit.AuditService
import site.komuna.reserve.audit.model.AuditType
@RestController
@RequestMapping("/google")
class GoogleController(
    private val googleService: GoogleOAuthService,
    private val properties: GoogleCalendarProperties,
    private val auditService: AuditService,

    ) {
    companion object {
        private val logger = KotlinLogging.logger {}
    }
    @GetMapping("/connect")
    @PreAuthorize("hasRole('MANAGER')")
    fun connect(): GoogleConnectResponse =
        GoogleConnectResponse(
            url = googleService.connect()
        )

    @GetMapping("/callback")
    fun callback(
        @RequestParam code: String,
        @RequestParam state: String,
    ): ResponseEntity<Void> {

        logger.info { "Google callback reached" }

        googleService.handleCallback(code, state)

        logger.info { "After Google callback" }

        return ResponseEntity
            .status(HttpStatus.FOUND)
            .location(URI.create(properties.frontendUrl))
            .build()
    }

    @PostMapping("/disconnect")
    @PreAuthorize("hasRole('MANAGER')")
    fun disconnect(): ResponseEntity<Void> {
        googleService.disconnect()
        return ResponseEntity.noContent().build()
    }

    @GetMapping("/status")
    @PreAuthorize("hasRole('MANAGER')")
    fun status(): Map<String, Boolean> =
        mapOf("connected" to googleService.isConnected())
}