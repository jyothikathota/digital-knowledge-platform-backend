package com.dkp.access.repository;

import com.dkp.access.entity.AccessPermission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface AccessPermissionRepository extends JpaRepository<AccessPermission, Long> {

    List<AccessPermission> findByUserId(Long userId);

    List<AccessPermission> findByContentId(Long contentId);

    Optional<AccessPermission> findByUserIdAndContentIdAndStatus(Long userId, Long contentId, String status);

    Optional<AccessPermission> findByUserIdAndContentId(Long userId, Long contentId);

    long countByStatus(String status);

    List<AccessPermission> findByStatus(String status);
}
