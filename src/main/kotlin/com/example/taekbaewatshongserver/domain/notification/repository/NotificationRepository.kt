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

interface NotificationRepository : JpaRepository<Notification, Long> {

    @EntityGraph(attributePaths = ["parcel"])
    fun findByRecipientOrderByIdDesc(recipient: User, pageable: Pageable): List<Notification>

    @EntityGraph(attributePaths = ["parcel"])
    fun findByRecipientAndIdLessThanOrderByIdDesc(recipient: User, id: Long, pageable: Pageable): List<Notification>

    fun countByRecipientAndIsReadFalse(recipient: User): Long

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
