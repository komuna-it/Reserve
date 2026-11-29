package site.komuna.reserve.google.oauth

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import site.komuna.reserve.google.oauth.model.GoogleConnectionEntity

@Repository
interface GoogleRepository : JpaRepository<GoogleConnectionEntity, Long>
{
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT g FROM GoogleConnectionEntity g WHERE g.id = :id")
    fun findByIdForUpdate(@Param("id") id: Long): GoogleConnectionEntity?
}