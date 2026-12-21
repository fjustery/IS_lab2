package com.p3319.lab2.service;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.p3319.lab2.entity.ImportOperation;
import com.p3319.lab2.entity.S3CleanupTask;
import com.p3319.lab2.entity.enums.ImportStatus;
import com.p3319.lab2.exception.StorageException;
import com.p3319.lab2.repository.ImportOperationRepository;
import com.p3319.lab2.repository.S3CleanupTaskRepository;
import com.p3319.lab2.storage.S3StorageService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ImportSagaRecoveryService {

    private static final Logger log = LoggerFactory.getLogger(ImportSagaRecoveryService.class);
    private static final long PENDING_RECOVERY_GRACE_SECONDS = 10;
    private static final long ORPHAN_STAGING_GRACE_SECONDS = 120;

    private final ImportOperationRepository importOperationRepository;
    private final S3CleanupTaskRepository cleanupTaskRepository;
    private final ImportJournalService journalService;
    private final S3StorageService s3StorageService;

    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnStartup() {
        recoverAll(true);
    }

    @Scheduled(fixedDelay = 15000, initialDelay = 15000)
    public void recoverScheduled() {
        recoverAll(false);
    }

    public void recoverAll(boolean startup) {
        try {
            recoverPendingImports(startup);
            processCleanupTasks();
            cleanupOrphanStagingObjects(startup);
        } catch (RuntimeException e) {
            log.warn("Ошибка фонового восстановления саги импорта: {}", e.getMessage());
        }
    }

    private void recoverPendingImports(boolean startup) {
        List<ImportOperation> pending = startup
                ? importOperationRepository.findAllByStatus(ImportStatus.PENDING)
                : importOperationRepository.findAllByStatusAndCreatedAtBefore(
                        ImportStatus.PENDING, ZonedDateTime.now().minusSeconds(PENDING_RECOVERY_GRACE_SECONDS));

        for (ImportOperation op : pending) {
            try {
                String stagingKey = op.getStagingKey();
                String fileKey = op.getFileKey();

                if (fileKey != null && s3StorageService.exists(fileKey)) {
                    if (stagingKey != null) {
                        s3StorageService.deleteOrScheduleCleanup(stagingKey);
                    }
                    journalService.markSuccess(op.getId());
                    log.info("Восстановлена операция импорта #{}: файл уже в S3, переведена в SUCCESS", op.getId());
                } else if (stagingKey != null && fileKey != null && s3StorageService.exists(stagingKey)) {
                    s3StorageService.commitUpload(stagingKey, fileKey);
                    journalService.markSuccess(op.getId());
                    log.info("Восстановлена операция импорта #{}: файл перенесён из staging в committed, переведена в SUCCESS",
                            op.getId());
                } else {
                    journalService.markFailed(op.getId());
                    log.warn("Операция импорта #{} не содержит файла в S3, переведена в FAILED", op.getId());
                }
            } catch (StorageException e) {
                log.warn("S3 недоступно при восстановлении операции #{}, повтор на следующем цикле: {}",
                        op.getId(), e.getMessage());
            }
        }
    }

    private void processCleanupTasks() {
        List<S3CleanupTask> tasks = cleanupTaskRepository.findAll();
        for (S3CleanupTask task : tasks) {
            try {
                s3StorageService.deleteOrThrow(task.getObjectKey());
                cleanupTaskRepository.delete(task);
                log.info("Успешно удалён отложенный объект S3: {}", task.getObjectKey());
            } catch (StorageException e) {
                task.setAttempts(task.getAttempts() + 1);
                cleanupTaskRepository.save(task);
                log.warn("Повторная попытка #{} удаления {} из S3 не удалась: {}",
                        task.getAttempts(), task.getObjectKey(), e.getMessage());
            }
        }
    }

    private void cleanupOrphanStagingObjects(boolean startup) {
        Instant cutoff = startup ? Instant.now() : Instant.now().minusSeconds(ORPHAN_STAGING_GRACE_SECONDS);
        List<String> staleStagingKeys;
        try {
            staleStagingKeys = s3StorageService.listStagingObjectsOlderThan(cutoff);
        } catch (StorageException e) {
            return;
        }
        if (staleStagingKeys.isEmpty()) {
            return;
        }

        Set<String> activeStagingKeys = importOperationRepository.findAllByStatus(ImportStatus.PENDING).stream()
                .map(ImportOperation::getStagingKey)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        for (String key : staleStagingKeys) {
            if (!activeStagingKeys.contains(key)) {
                s3StorageService.deleteOrScheduleCleanup(key);
                log.info("Удалён осиротевший временный объект S3: {}", key);
            }
        }
    }
}
