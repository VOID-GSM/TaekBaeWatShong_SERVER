package com.example.taekbaewatshongserver.domain.notification.repository

import com.example.taekbaewatshongserver.domain.notification.entity.Notification
import com.example.taekbaewatshongserver.domain.notification.entity.NotificationType
import com.example.taekbaewatshongserver.domain.parcel.entity.Parcel
import com.example.taekbaewatshongserver.domain.user.entity.User
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.EntityGraph
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDateTime

interface NotificationRepository : JpaRepository<Notification, Long> {

    // 목록·안 읽은 수·일괄 처리는 사용자가 지운 알림을 빼고 본다. 중복 발송 확인(exists...)은 지운 알림도 포함해야 한다.
    @EntityGraph(attributePaths = ["parcel"])
    fun findByRecipientAndDeletedAtIsNullOrderByIdDesc(recipient: User, pageable: Pageable): List<Notification>

    @EntityGraph(attributePaths = ["parcel"])
    fun findByRecipientAndIdLessThanAndDeletedAtIsNullOrderByIdDesc(recipient: User, id: Long, pageable: Pageable): List<Notification>

    fun countByRecipientAndIsReadFalseAndDeletedAtIsNull(recipient: User): Long

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Notification n set n.isRead = true where n.recipient = :recipient and n.isRead = false and n.deletedAt is null")
    fun markAllAsReadOf(@Param("recipient") recipient: User): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Notification n set n.deletedAt = :now where n.recipient = :recipient and n.deletedAt is null")
    fun softDeleteAllOf(@Param("recipient") recipient: User, @Param("now") now: LocalDateTime): Int

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update Notification n set n.deletedAt = :now where n.recipient = :recipient and n.id in :ids and n.deletedAt is null")
    fun softDeleteAllOfByIds(@Param("recipient") recipient: User, @Param("ids") ids: Collection<Long>, @Param("now") now: LocalDateTime): Int

    fun existsByParcelAndTypeAndUnclaimedDays(parcel: Parcel, type: NotificationType, unclaimedDays: Int): Boolean

    fun existsByParcelAndRecipientAndType(parcel: Parcel, recipient: User, type: NotificationType): Boolean

    // 택배를 지우기 전에 호출해야 외래 키에 걸리지 않는다.
    @Modifying(flushAutomatically = true)
    @Query("delete from Notification n where n.parcel = :parcel")
    fun deleteAllByParcel(@Param("parcel") parcel: Parcel): Int

    // 받은 알림과, 이 사용자의 택배를 가리키는 알림을 함께 지운다. 택배를 지우기 전에 호출해야 한다.
    @Modifying(flushAutomatically = true)
    @Query(
        """
        delete from Notification n
        where n.recipient = :user
           or n.parcel.id in (select p.id from Parcel p where p.owner = :user)
        """,
    )
    fun deleteAllOf(@Param("user") user: User): Int
}
