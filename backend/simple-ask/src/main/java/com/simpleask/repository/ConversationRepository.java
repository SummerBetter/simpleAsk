package com.simpleask.repository;

import com.simpleask.entity.Conversation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {

    @Modifying
    @Query("UPDATE Conversation c SET c.title = :title WHERE c.id = :id AND c.title = '新对话'")
    int setTitleIfNew(@Param("id") Long id, @Param("title") String title);
}
