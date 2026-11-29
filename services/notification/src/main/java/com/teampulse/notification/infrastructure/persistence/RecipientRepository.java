package com.teampulse.notification.infrastructure.persistence;

import com.teampulse.notification.domain.Recipient;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface RecipientRepository extends JpaRepository<Recipient, UUID> {

    /** Recipients homed in a subtree, paged by id for fan-out (P6.2: 10,000 recipients in < 2 min). */
    @Query("""
            select r.id from Recipient r
            where (r.homePath = :scope or r.homePath like concat(:scope, '/%')) and r.id > :after
            order by r.id""")
    List<UUID> idsUnder(@Param("scope") String scopePath, @Param("after") UUID after, Limit limit);
}
