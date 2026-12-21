package com.p3319.lab2.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.p3319.lab2.entity.S3CleanupTask;
import com.p3319.lab2.repository.S3CleanupTaskRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class S3CleanupService {

    private static final Logger log = LoggerFactory.getLogger(S3CleanupService.class);

    private final S3CleanupTaskRepository cleanupTaskRepository;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void enqueue(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            return;
        }
        try {
            if (!cleanupTaskRepository.existsByObjectKey(objectKey)) {
                S3CleanupTask task = new S3CleanupTask();
                task.setObjectKey(objectKey);
                cleanupTaskRepository.save(task);
            }
        } catch (DataIntegrityViolationException ignored) {
        } catch (RuntimeException e) {
            log.warn("Не удалось сохранить задачу очистки S3 для {}: {}", objectKey, e.getMessage());
        }
    }
}
