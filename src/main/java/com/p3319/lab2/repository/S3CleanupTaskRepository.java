package com.p3319.lab2.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.p3319.lab2.entity.S3CleanupTask;

@Repository
public interface S3CleanupTaskRepository extends JpaRepository<S3CleanupTask, Long> {
    boolean existsByObjectKey(String objectKey);
}
