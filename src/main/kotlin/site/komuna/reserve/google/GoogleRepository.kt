package site.komuna.reserve.google

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface GoogleRepository : JpaRepository<GoogleConnectionEntity, Long>