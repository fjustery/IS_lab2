package com.p3319.lab2.service;

import java.util.List;
import java.util.function.BiConsumer;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import com.p3319.lab2.dto.imports.ImportOperationResponseDto;
import com.p3319.lab2.dto.organization.OrganizationRequestDto;
import com.p3319.lab2.dto.person.PersonRequestDto;
import com.p3319.lab2.dto.product.ProductImportDto;
import com.p3319.lab2.dto.product.ProductRequestDto;
import com.p3319.lab2.entity.User;
import com.p3319.lab2.exception.ConflictException;
import com.p3319.lab2.exception.ImportRejectedException;
import com.p3319.lab2.exception.ResourceNotFoundException;
import com.p3319.lab2.imports.ImportFile;
import com.p3319.lab2.imports.ImportFileParser;
import com.p3319.lab2.imports.ImportItemReader;

import tools.jackson.databind.JsonNode;

@Service
public class ImportService {

    private final ImportFileParser parser;
    private final ImportItemReader reader;
    private final ProductService productService;
    private final OrganizationService organizationService;
    private final PersonService personService;
    private final ImportJournalService journalService;
    private final TransactionTemplate transactionTemplate;

    public ImportService(
            ImportFileParser parser,
            ImportItemReader reader,
            ProductService productService,
            OrganizationService organizationService,
            PersonService personService,
            ImportJournalService journalService,
            PlatformTransactionManager transactionManager) {
        this.parser = parser;
        this.reader = reader;
        this.productService = productService;
        this.organizationService = organizationService;
        this.personService = personService;
        this.journalService = journalService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);
    }

    public ImportOperationResponseDto importFile(MultipartFile file, User user) {
        try {
            ImportFile importFile = parser.parse(file);
            return transactionTemplate.execute(status -> execute(importFile, user));
        } catch (RuntimeException e) {
            journalService.recordFailure(user);
            throw e;
        }
    }

    private ImportOperationResponseDto execute(ImportFile importFile, User user) {
        int created = switch (importFile.resourceType()) {
            case PRODUCTS -> importAll(importFile.items(), ProductImportDto.class, this::createProduct);
            case ORGANIZATIONS -> importAll(importFile.items(), OrganizationRequestDto.class,
                    (dto, index) -> organizationService.create(dto, false));
            case PERSONS -> importAll(importFile.items(), PersonRequestDto.class,
                    (dto, index) -> personService.create(dto, false));
        };
        return journalService.recordSuccess(user, created);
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
