package site.komuna.reserve.settings

import io.github.oshai.kotlinlogging.KotlinLogging
import org.hibernate.validator.internal.util.CollectionHelper.newArrayList
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.*
import site.komuna.reserve.settings.model.ChangeSettingsRequest
import site.komuna.reserve.settings.model.SettingsDto
import site.komuna.reserve.settings.model.SettingsKey
import site.komuna.reserve.user.UserService

@RestController
@RequestMapping("/settings")
class SettingsController(
    private val service: SettingsService,
    private val userService: UserService
) {
    companion object {
        private val logger = KotlinLogging.logger {}
    }

    @PatchMapping("")
    @PreAuthorize("hasAnyRole('ADMIN', 'MANAGER')")
    fun updateSettings(@RequestBody request: ChangeSettingsRequest, authentication: Authentication): ResponseEntity<List<SettingsDto>> {
        val settings = newArrayList<SettingsDto>()

        request.settings.forEach { requestSetting ->
            val key = requestSetting.key
            val value = requestSetting.value

            logger.info { "Received a request from user id ${authentication.name} to change settings ${key.name} to $value" }

            val response = SettingsDto(service.changeSetting(key.name, value))
            settings.add(response)

            logger.info { "Changed settings ${response.key} to ${response.value}" }
        }

        return ResponseEntity.ok(settings)
    }

    @GetMapping("")
    fun getSettingKey(
        @RequestParam(defaultValue = "false") all: Boolean,
        @RequestParam(required = false) keys: List<SettingsKey>?,
        authentication: Authentication
    ): ResponseEntity<List<SettingsDto>> {

        val requestedBy = userService.findById(authentication.name.toLong())
        val settings = newArrayList<SettingsDto>()

        if (all) {
            logger.info { "Received a request from user id ${authentication.name} to get all settings" }
            service.getAllSettings(requestedBy).forEach {
                settings.add(SettingsDto(it))
            }
        } else keys?.forEach {
            val dto = SettingsDto(service.getSetting(it.name, requestedBy))
            settings.add(dto)
        }

        return ResponseEntity.ok(settings)
    }

    @GetMapping("/public")
    fun getPublicSettings(): ResponseEntity<List<SettingsDto>> {
        logger.info { "Received a request to get public settings" }

        val settings = service.getPublicSettings()
            .map { SettingsDto(it) }

        return ResponseEntity.ok(settings)
    }

    @PostMapping("/reload")
    fun reloadSettings(): ResponseEntity<Void> {
        service.initialize()
        return ResponseEntity.ok().build()
    }
}