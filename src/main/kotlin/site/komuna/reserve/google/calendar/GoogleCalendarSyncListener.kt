package site.komuna.reserve.google.calendar

import io.github.oshai.kotlinlogging.KotlinLogging
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import site.komuna.reserve.google.calendar.model.ReservationGoogleSyncEvent

@Component
class GoogleCalendarSyncListener(
    private val googleCalendarService: GoogleCalendarService,
) {
    companion object {
        private val logger = KotlinLogging.logger {}
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun handle(event: ReservationGoogleSyncEvent) {
        try {
            logger.info {
                "Starting Google Calendar synchronization for reservation ${event.reservationId}"
            }

            googleCalendarService.syncReservation(event.reservationId)

        } catch (exception: Exception) {
            logger.error(exception) {
                "Google Calendar synchronization failed for reservation ${event.reservationId}"
            }
        }
    }
}