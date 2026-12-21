package com.p3319.lab2.service;

import java.io.IOException;
import java.util.List;
import java.util.function.BiConsumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.web.multipart.MultipartFile;

import com.p3319.lab2.dto.imports.ImportOperationResponseDto;
import com.p3319.lab2.dto.organization.OrganizationRequestDto;
import com.p3319.lab2.dto.person.PersonRequestDto;
import com.p3319.lab2.dto.product.ProductImportDto;
import com.p3319.lab2.dto.product.ProductRequestDto;
import com.p3319.lab2.entity.User;
import com.p3319.lab2.exception.ConflictException;
import com.p3319.lab2.exception.ImportFormatException;
import com.p3319.lab2.exception.ImportRejectedException;
import com.p3319.lab2.exception.ResourceNotFoundException;
import com.p3319.lab2.imports.ImportFile;
import com.p3319.lab2.imports.ImportFileParser;
import com.p3319.lab2.imports.ImportItemReader;
import com.p3319.lab2.storage.PreparedFile;
import com.p3319.lab2.storage.S3StorageService;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.JsonNode;

@Service
@RequiredArgsConstructor
public class ImportService {

    private static final Logger log = LoggerFactory.getLogger(ImportService.class);

    private final ImportFileParser parser;
    private final ImportItemReader reader;
    private final ProductService productService;
    private final OrganizationService organizationService;
    private final PersonService personService;
    private final ImportJournalService journalService;
    private final S3StorageService s3StorageService;
    private final PlatformTransactionManager transactionManager;
    private final EntityManager entityManager;

    public ImportOperationResponseDto importFile(MultipartFile file, User user) {
        return importFile(file, user, false);
    }

    public ImportOperationResponseDto importFile(MultipartFile file, User user, boolean simulateFailure) {
        PreparedFile preparedFile = null;
        TransactionStatus txStatus = null;
        boolean dbCommitted = false;

        try {
            ImportFile importFile = parser.parse(file);
            byte[] fileBytes = readBytes(file);

            preparedFile = s3StorageService.prepareUpload(
                    fileBytes, file.getOriginalFilename(), file.getContentType());

            DefaultTransactionDefinition txDef = new DefaultTransactionDefinition();
            txDef.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
            txStatus = transactionManager.getTransaction(txDef);

            ImportOperationResponseDto pendingResult = execute(importFile, user, preparedFile);
            entityManager.flush();

            if (simulateFailure) {
                throw new RuntimeException("Симуляция ошибки бизнес-логики между БД и файловым хранилищем");
            }

            transactionManager.commit(txStatus);
            dbCommitted = true;

            s3StorageService.commitUpload(preparedFile);
            return journalService.markSuccess(pendingResult.getId());
        } catch (RuntimeException e) {
            if (!dbCommitted) {
                if (txStatus != null && !txStatus.isCompleted()) {
                    try {
                        transactionManager.rollback(txStatus);
                    } catch (RuntimeException rollbackEx) {
                        log.warn("Ошибка отката транзакции БД: {}", rollbackEx.getMessage());
                    }
                }

                if (preparedFile != null) {
                    s3StorageService.rollbackUpload(preparedFile);
                }

                if (!isDatabaseUnavailable(e)) {
                    try {
                        journalService.recordFailure(user);
                    } catch (RuntimeException journalEx) {
                        log.warn("Не удалось записать FAILED в журнал: {}", journalEx.getMessage());
                    }
                }
            } else {
                log.warn("БД зафиксирована в статусе PENDING, финализация файла в S3 будет повторена фоновым восстановлением: {}",
                        e.getMessage());
            }

            throw e;
        }
    }

    private boolean isDatabaseUnavailable(Throwable e) {
        Throwable current = e;
        while (current != null) {
            if (current instanceof CannotCreateTransactionException
                    || current instanceof DataAccessResourceFailureException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new ImportFormatException("Не удалось прочитать файл");
        }
    }

    private ImportOperationResponseDto execute(ImportFile importFile, User user, PreparedFile preparedFile) {
        int created = switch (importFile.resourceType()) {
            case PRODUCTS -> importAll(importFile.items(), ProductImportDto.class, this::createProduct);
            case ORGANIZATIONS -> importAll(importFile.items(), OrganizationRequestDto.class,
                    (dto, index) -> organizationService.create(dto, false));
            case PERSONS -> importAll(importFile.items(), PersonRequestDto.class,
                    (dto, index) -> personService.create(dto, false));
        };
        return journalService.recordPending(
                user, created, preparedFile.originalFileName(), preparedFile.stagingKey(), preparedFile.committedKey());
    }

    private void createProduct(ProductImportDto dto, int index) {
        if ((dto.getManufacturerId() == null) == (dto.getManufacturer() == null)) {
            throw new ImportRejectedException(
                    "Запись " + index + ", поле manufacturer: укажите либо manufacturerId, либо объект manufacturer");
        }
        if ((dto.getOwnerId() == null) == (dto.getOwner() == null)) {
            throw new ImportRejectedException(
                    "Запись " + index + ", поле owner: укажите либо ownerId, либо объект owner");
        }

        Long manufacturerId = dto.getManufacturer() != null
                ? organizationService.create(dto.getManufacturer(), false).getId()
                : dto.getManufacturerId();

        Long ownerId = dto.getOwner() != null
                ? personService.create(dto.getOwner(), false).getId()
                : dto.getOwnerId();

        ProductRequestDto productDto = new ProductRequestDto(
                dto.getName(),
                dto.getCoordinates(),
                dto.getUnitOfMeasure(),
                manufacturerId,
                dto.getPrice(),
                dto.getManufactureCost(),
                dto.getRating(),
                dto.getPartNumber(),
                ownerId
        );
        productService.create(productDto, false);
    }

    private <T> int importAll(List<JsonNode> items, Class<T> type, BiConsumer<T, Integer> creator) {
        for (int position = 0; position < items.size(); position++) {
            int index = position + 1;
            T dto = reader.read(items.get(position), type, index);
            try {
                creator.accept(dto, index);
            } catch (ResourceNotFoundException e) {
                throw new ImportRejectedException("Запись " + index + ": " + e.getMessage());
            } catch (ConflictException e) {
                throw new ConflictException("Запись " + index + ": " + e.getMessage());
            }
        }
        return items.size();
    }
}
