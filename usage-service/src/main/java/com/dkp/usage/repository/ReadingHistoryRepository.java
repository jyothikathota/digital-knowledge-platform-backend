package com.dkp.usage.repository;

import com.dkp.usage.entity.ReadingHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ReadingHistoryRepository extends JpaRepository<ReadingHistory, Long> {

    List<ReadingHistory> findByUserIdOrderByLastAccessedDesc(Long userId);

    List<ReadingHistory> findByContentIdOrderByLastAccessedDesc(Long contentId);

    Optional<ReadingHistory> findTopByUserIdAndContentIdAndActionOrderByLastAccessedDesc(Long userId, Long contentId, String action);

    @Query("SELECT COUNT(DISTINCT r.contentId) FROM ReadingHistory r WHERE r.userId = :userId")
    long countDistinctContentByUserId(@Param("userId") Long userId);

    @Query("SELECT COALESCE(SUM(r.duration), 0) FROM ReadingHistory r WHERE r.userId = :userId")
    long sumDurationByUserId(@Param("userId") Long userId);
}
