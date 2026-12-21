package com.p3319.lab2.storage;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

@Service
public class S3StorageService {

    private static final Logger log = LoggerFactory.getLogger(S3StorageService.class);

    private final S3Client s3Client;
    private final S3CleanupService cleanupService;
    private final String bucket;

    public S3StorageService(
            S3Client s3Client,
            S3CleanupService cleanupService,
            @Value("${app.storage.s3.bucket}") String bucket) {
        this.s3Client = s3Client;
        this.cleanupService = cleanupService;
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
        commitUpload(prepared.stagingKey(), prepared.committedKey());
    }

    public void commitUpload(String stagingKey, String committedKey) {
        try {
            CopyObjectRequest copyRequest = CopyObjectRequest.builder()
                    .sourceBucket(bucket)
                    .sourceKey(stagingKey)
                    .destinationBucket(bucket)
                    .destinationKey(committedKey)
                    .build();
            s3Client.copyObject(copyRequest);
            deleteOrScheduleCleanup(stagingKey);
        } catch (SdkException e) {
            throw new StorageException("Файловое хранилище недоступно при фиксации файла", e);
        }
    }

    public void rollbackUpload(PreparedFile prepared) {
        if (prepared == null) {
            return;
        }
        deleteOrScheduleCleanup(prepared.stagingKey());
    }

    public List<String> listStagingObjectsOlderThan(Instant cutoff) {
        List<String> keys = new ArrayList<>();
        try {
            String continuationToken = null;
            do {
                ListObjectsV2Request.Builder req = ListObjectsV2Request.builder()
                        .bucket(bucket)
                        .prefix("staging/");
                if (continuationToken != null) {
                    req.continuationToken(continuationToken);
                }
                ListObjectsV2Response response = s3Client.listObjectsV2(req.build());
                for (S3Object obj : response.contents()) {
                    if (obj.lastModified() == null || obj.lastModified().isBefore(cutoff)) {
                        keys.add(obj.key());
                    }
                }
                continuationToken = Boolean.TRUE.equals(response.isTruncated())
                        ? response.nextContinuationToken()
                        : null;
            } while (continuationToken != null);
            return keys;
        } catch (NoSuchBucketException e) {
            return List.of();
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return List.of();
            }
            throw new StorageException("Файловое хранилище недоступно при сканировании staging/", e);
        } catch (SdkException e) {
            throw new StorageException("Файловое хранилище недоступно при сканировании staging/", e);
        }
    }

    public boolean exists(String key) {
        try {
            s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(bucket)
                    .key(key)
                    .build());
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return false;
            }
            throw new StorageException("Файловое хранилище недоступно при проверке файла", e);
        } catch (SdkException e) {
            throw new StorageException("Файловое хранилище недоступно при проверке файла", e);
        }
    }

    public void deleteOrThrow(String key) {
        try {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(bucket)
                    .key(key)
                    .build());
        } catch (NoSuchKeyException ignored) {
        } catch (S3Exception e) {
            if (e.statusCode() != 404) {
                throw new StorageException("Не удалось удалить объект " + key + " из S3", e);
            }
        } catch (SdkException e) {
            throw new StorageException("Не удалось удалить объект " + key + " из S3", e);
        }
    }

    public void deleteOrScheduleCleanup(String key) {
        if (key == null || key.isBlank()) {
            return;
        }
        try {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(bucket)
                    .key(key)
                    .build());
        } catch (NoSuchKeyException ignored) {
        } catch (S3Exception e) {
            if (e.statusCode() != 404) {
                log.warn("Не удалось удалить объект {} из S3, поставлен в очередь очистки: {}", key, e.getMessage());
                cleanupService.enqueue(key);
            }
        } catch (SdkException e) {
            log.warn("Не удалось удалить объект {} из S3, поставлен в очередь очистки: {}", key, e.getMessage());
            cleanupService.enqueue(key);
        }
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
