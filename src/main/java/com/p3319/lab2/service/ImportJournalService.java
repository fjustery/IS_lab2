package com.p3319.lab2.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.p3319.lab2.dto.imports.ImportOperationResponseDto;
import com.p3319.lab2.entity.ImportOperation;
import com.p3319.lab2.entity.User;
import com.p3319.lab2.entity.enums.ImportStatus;
import com.p3319.lab2.entity.enums.Role;
import com.p3319.lab2.exception.ForbiddenException;
import com.p3319.lab2.exception.ResourceNotFoundException;
import com.p3319.lab2.mapper.EntityMapper;
import com.p3319.lab2.repository.ImportOperationRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ImportJournalService {

  private static final int MAX_PAGE_SIZE = 100;

  private final ImportOperationRepository importOperationRepository;
  private final EntityMapper mapper;

  @Transactional
  public ImportOperationResponseDto recordPending(
      User user, int addedCount, String fileName, String stagingKey, String fileKey) {
    ImportOperation importOperation = new ImportOperation();
    importOperation.setUser(user);
    importOperation.setAddedCount(addedCount);
    importOperation.setFileName(fileName);
    importOperation.setStagingKey(stagingKey);
    importOperation.setFileKey(fileKey);
    importOperation.setStatus(ImportStatus.PENDING);
    return mapper.toDto(importOperationRepository.save(importOperation));
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public ImportOperationResponseDto markSuccess(Long operationId) {
    ImportOperation operation = importOperationRepository.findWithUserById(operationId)
        .orElseThrow(() -> new ResourceNotFoundException("Операция импорта #" + operationId + " не найдена"));
    operation.setStatus(ImportStatus.SUCCESS);
    operation.setStagingKey(null);
    return mapper.toDto(importOperationRepository.save(operation));
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void markFailed(Long operationId) {
    importOperationRepository.findById(operationId).ifPresent(operation -> {
      operation.setStatus(ImportStatus.FAILED);
      operation.setAddedCount(null);
      operation.setFileName(null);
      operation.setStagingKey(null);
      operation.setFileKey(null);
      importOperationRepository.save(operation);
    });
  }

  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void recordFailure(User user) {
    ImportOperation importOperation = new ImportOperation();
    importOperation.setUser(user);
    importOperation.setAddedCount(null);
    importOperation.setFileName(null);
    importOperation.setStagingKey(null);
    importOperation.setFileKey(null);
    importOperation.setStatus(ImportStatus.FAILED);
    importOperationRepository.save(importOperation);
  }

  @Transactional(readOnly = true)
  public Page<ImportOperationResponseDto> getAll(User user, Pageable pageable) {
    Pageable page = PageRequest.of(pageable.getPageNumber(), Math.min(pageable.getPageSize(), MAX_PAGE_SIZE));
    Page<ImportOperation> operations = user.getRole() == Role.ADMIN
        ? importOperationRepository.findAllByOrderByIdDesc(page)
        : importOperationRepository.findAllByUserIdOrderByIdDesc(user.getId(), page);
    return operations.map(mapper::toDto);
  }

  @Transactional(readOnly = true)
  public ImportOperation getOperationForDownload(Long id, User user) {
    ImportOperation operation = importOperationRepository.findWithUserById(id)
        .orElseThrow(() -> new ResourceNotFoundException("Операция импорта #" + id + " не найдена"));

    if (user.getRole() != Role.ADMIN && !operation.getUser().getId().equals(user.getId())) {
      throw new ForbiddenException("Нет доступа к файлу этой операции импорта");
    }

    if (operation.getStatus() != ImportStatus.SUCCESS
        || operation.getFileKey() == null
        || operation.getFileKey().isBlank()) {
      throw new ResourceNotFoundException("Для операции импорта #" + id + " файл не сохранён");
    }

    return operation;
  }
}
