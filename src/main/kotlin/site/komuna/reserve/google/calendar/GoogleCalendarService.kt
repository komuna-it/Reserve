package site.komuna.reserve.google.calendar

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.web.client.HttpClientErrorException
import org.springframework.web.client.RestClient
import site.komuna.reserve.google.calendar.model.GoogleCalendarProperties
import site.komuna.reserve.google.calendar.model.GoogleCalendarEventDateTime
import site.komuna.reserve.google.calendar.model.GoogleCalendarEventRequest
import site.komuna.reserve.google.calendar.model.GoogleCalendarEventResponse
import site.komuna.reserve.google.token.GoogleTokenService
import site.komuna.reserve.reservation.ReservationRepository
import site.komuna.reserve.reservation.model.ReservationEntity
import site.komuna.reserve.reservation.model.ReservationStatus
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import site.komuna.reserve.audit.AuditService
import site.komuna.reserve.audit.model.AuditType
@Service
class GoogleCalendarService(
    private val reservationRepository: ReservationRepository,
    private val googleTokenService: GoogleTokenService,
    private val properties: GoogleCalendarProperties,
    private val restClient: RestClient,
    private val auditService: AuditService,

    ) {
    companion object {
        private val logger = KotlinLogging.logger {}
        private val formatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME

        private val syncableStatuses = setOf(
            ReservationStatus.CREATED,
            ReservationStatus.CONFIRMED,
        )
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun syncReservation(reservationId: Long) {
        logger.info {
            "Transaction active: ${
                TransactionSynchronizationManager.isActualTransactionActive()
            }"
        }
        val reservation = reservationRepository.findById(reservationId)
            .orElseThrow {
                IllegalStateException("Reservation $reservationId not found")
            }

        if (reservation.status !in syncableStatuses) {
            auditService.log(
                type = AuditType.GOOGLE_CALENDAR_SYNC_SKIPPED,
                actor = null,
                properties = mapOf(
                    "reservationId" to reservationId,
                    "reason" to "INVALID_STATUS",
                    "reservationStatus" to reservation.status.name
                )
            )

            logger.info {
                "Skipping Google sync for reservation $reservationId. Status: ${reservation.status}"
            }

            return
        }

        if (reservation.googleSynced) {
            auditService.log(
                type = AuditType.GOOGLE_CALENDAR_SYNC_SKIPPED,
                actor = null,
                properties = mapOf(
                    "reservationId" to reservationId,
                    "reason" to "ALREADY_SYNCED",
                    "googleEventId" to reservation.googleEventId
                )
            )

            logger.info {
                "Reservation $reservationId is already synchronized with Google Calendar"
            }

            return
        }

        val eventId = reservation.googleEventId
            ?.takeIf { it.isNotBlank() }
            ?: generateEventId(reservationId)

        try {
            val accessToken = googleTokenService.getAccessToken()
            val event = buildEvent(reservation, eventId)

            val response = restClient.post()
                .uri(properties.eventsUri)
                .header(HttpHeaders.AUTHORIZATION, "Bearer $accessToken")
                .contentType(MediaType.APPLICATION_JSON)
                .body(event)
                .retrieve()
                .body(GoogleCalendarEventResponse::class.java)

            val createdEventId = response?.id
                ?: throw IllegalStateException(
                    "Google returned an empty event response for reservation $reservationId"
                )

            reservation.googleEventId = createdEventId
            reservation.googleSynced = true

            reservationRepository.save(reservation)

            auditService.log(
                type = AuditType.GOOGLE_CALENDAR_EVENT_CREATED,
                actor = null,
                properties = mapOf(
                    "reservationId" to reservationId,
                    "googleEventId" to createdEventId,
                    "reservationStatus" to reservation.status.name,
                    "roomId" to reservation.room.id,
                    "organizationId" to reservation.organization?.id
                )
            )

            logger.info {
                "Reservation $reservationId synchronized with Google Calendar. Event ID: $createdEventId"
            }

        } catch (exception: HttpClientErrorException.Conflict) {
            /*
             * The event may already exist because:
             * - a previous request succeeded but the application did not save its response;
             * - another synchronization worker created it concurrently.
             *
             * Since the event ID is deterministic and reservation-specific,
             * we can safely treat this conflict as an already-created event.
             */
            reservation.googleEventId = eventId
            reservation.googleSynced = true

            reservationRepository.save(reservation)

            auditService.log(
                type = AuditType.GOOGLE_CALENDAR_EVENT_ALREADY_EXISTS,
                actor = null,
                properties = mapOf(
                    "reservationId" to reservationId,
                    "googleEventId" to eventId,
                    "status" to "ALREADY_EXISTS"
                )
            )

            logger.info {
                "Google Calendar event $eventId already exists. Reservation $reservationId marked as synchronized."
            }
        }
        catch (exception: Exception) {
            auditService.log(
                type = AuditType.GOOGLE_CALENDAR_SYNC_FAILED,
                actor = null,
                properties = mapOf(
                    "reservationId" to reservationId,
                    "status" to "FAILED",
                    "errorType" to exception::class.simpleName
                )
            )

            logger.error(exception) {
                "Google Calendar synchronization failed for reservation $reservationId"
            }

            throw exception
        }
    }

    private fun buildEvent(
        reservation: ReservationEntity,
        eventId: String,
    ): GoogleCalendarEventRequest {
        val zoneId = ZoneId.of(properties.timeZone)

        val start = reservation.startAt
            .atZoneSameInstant(zoneId)
            .toOffsetDateTime()
            .format(formatter)

        val end = reservation.endAt
            .atZoneSameInstant(zoneId)
            .toOffsetDateTime()
            .format(formatter)

        val organizationName = reservation.organization?.name
            ?: "Rezerwacja prywatna"

        val description = buildString {
            appendLine("Rezerwacja: ${reservation.id}")
            appendLine("Status: ${reservation.status}")
            appendLine("Typ: ${reservation.type}")
            appendLine("Sala: ${reservation.room.name}")
            appendLine("Użytkownik: ${reservation.user.nick}")
            appendLine("Organizacja: $organizationName")
            appendLine("Opłacona: ${if (reservation.paid) "Tak" else "Nie"}")
        }

        return GoogleCalendarEventRequest(
            id = eventId,
            summary = "${reservation.room.name} – ${reservation.user.nick}",
            description = description,
            start = GoogleCalendarEventDateTime(
                dateTime = start,
                timeZone = properties.timeZone,
            ),
            end = GoogleCalendarEventDateTime(
                dateTime = end,
                timeZone = properties.timeZone,
            ),
        )
    }

    /**
     * Google Calendar custom event IDs must use lowercase base32hex characters.
     * "reserve" and decimal digits satisfy that restriction.
     */
    private fun generateEventId(reservationId: Long): String =
        "reserve$reservationId"
}