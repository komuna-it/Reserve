package site.komuna.reserve.google.calendar

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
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

@Service
class GoogleCalendarService(
    private val reservationRepository: ReservationRepository,
    private val googleTokenService: GoogleTokenService,
    private val properties: GoogleCalendarProperties,
    private val restClient: RestClient,
) {
    companion object {
        private val logger = KotlinLogging.logger {}
        private val formatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME

        private val syncableStatuses = setOf(
            ReservationStatus.CREATED,
            ReservationStatus.CONFIRMED,
        )
    }

    @Transactional
    fun syncReservation(reservationId: Long) {
        val reservation = reservationRepository.findById(reservationId)
            .orElseThrow {
                IllegalStateException("Reservation $reservationId not found")
            }

        if (reservation.status !in syncableStatuses) {
            logger.info {
                "Skipping Google sync for reservation $reservationId. Status: ${reservation.status}"
            }
            return
        }

        if (reservation.googleSynced) {
            logger.info {
                "Reservation $reservationId is already synchronized with Google Calendar"
            }
            return
        }

        val eventId = reservation.googleEventId
            ?.takeIf { it.isNotBlank() }
            ?: generateEventId(reservationId)

        val accessToken = googleTokenService.getAccessToken()

        val event = buildEvent(reservation, eventId)

        try {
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

            logger.info {
                "Google Calendar event $eventId already exists. Reservation $reservationId marked as synchronized."
            }
        }
    }

    private fun buildEvent(
        reservation: ReservationEntity, eventId: String, ): GoogleCalendarEventRequest {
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
            id = generateEventId(requireNotNull(reservation.id)),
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