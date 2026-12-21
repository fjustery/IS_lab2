package com.p3319.lab2.storage;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.p3319.lab2.exception.ResourceNotFoundException;
import com.p3319.lab2.exception.StorageException;

import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.BucketAlreadyExistsException;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.CreateBucketRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;

@Service
public class S3StorageService {

    private static final Logger log = LoggerFactory.getLogger(S3StorageService.class);

    private final S3Client s3Client;
    private final String bucket;

    public S3StorageService(S3Client s3Client, @Value("${app.storage.s3.bucket}") String bucket) {
        this.s3Client = s3Client;
        this.bucket = bucket;
    }

    public PreparedFile prepareUpload(byte[] content, String originalFileName, String contentType) {
        String safeFileName = sanitizeFileName(originalFileName);
        String txId = UUID.randomUUID().toString();
        String stagingKey = "staging/" + txId + "/" + safeFileName;
        String committedKey = "committed/" + txId + "/" + safeFileName;

        try {
            ensureBucketExists();
            PutObjectRequest request = PutObjectRequest.builder()
                    .bucket(bucket)
                    .key(stagingKey)
                    .contentType(contentType != null ? contentType : "application/json")
                    .build();
            s3Client.putObject(request, RequestBody.fromBytes(content));
            return new PreparedFile(txId, stagingKey, committedKey,
                    originalFileName != null ? originalFileName : safeFileName);
        } catch (SdkException e) {
            throw new StorageException("Файловое хранилище недоступно при подготовке загрузки файла", e);
        }
    }

    public void commitUpload(PreparedFile prepared) {
        try {
            CopyObjectRequest copyRequest = CopyObjectRequest.builder()
                    .sourceBucket(bucket)
                    .sourceKey(prepared.stagingKey())
                    .destinationBucket(bucket)
                    .destinationKey(prepared.committedKey())
                    .build();
            s3Client.copyObject(copyRequest);
            deleteQuietly(prepared.stagingKey());
        } catch (SdkException e) {
            throw new StorageException("Файловое хранилище недоступно при фиксации файла", e);
        }
    }

    public void rollbackUpload(PreparedFile prepared) {
        if (prepared == null) {
            return;
        }
        deleteQuietly(prepared.stagingKey());
        deleteQuietly(prepared.committedKey());
    }

    public byte[] download(String fileKey) {
        try {
            GetObjectRequest request = GetObjectRequest.builder()
                    .bucket(bucket)
                    .key(fileKey)
                    .build();
            return s3Client.getObjectAsBytes(request).asByteArray();
        } catch (NoSuchKeyException e) {
            throw new ResourceNotFoundException("Файл не найден в хранилище: " + fileKey);
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                throw new ResourceNotFoundException("Файл не найден в хранилище: " + fileKey);
            }
            throw new StorageException("Файловое хранилище недоступно при скачивании файла", e);
        } catch (SdkException e) {
            throw new StorageException("Файловое хранилище недоступно при скачивании файла", e);
        }
    }

    private void ensureBucketExists() {
        try {
            s3Client.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
        } catch (NoSuchBucketException e) {
            createBucket();
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                createBucket();
            } else {
                throw e;
            }
        }
    }

    private void createBucket() {
        try {
            s3Client.createBucket(CreateBucketRequest.builder().bucket(bucket).build());
        } catch (BucketAlreadyOwnedByYouException | BucketAlreadyExistsException ignored) {
        }
    }

    private void deleteQuietly(String key) {
        try {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(bucket)
                    .key(key)
                    .build());
        } catch (SdkException e) {
            log.warn("Не удалось удалить объект {} из S3 при откате/очистке: {}", key, e.getMessage());
        }
    }

    private String sanitizeFileName(String originalFileName) {
        if (originalFileName == null || originalFileName.isBlank()) {
            return "import.json";
        }
        String baseName = originalFileName.replace('\\', '/');
        int slash = baseName.lastIndexOf('/');
        if (slash >= 0) {
            baseName = baseName.substring(slash + 1);
        }
        String sanitized = baseName.replaceAll("[^a-zA-Z0-9._-]", "_");
        return sanitized.isBlank() ? "import.json" : sanitized;
    }
}
