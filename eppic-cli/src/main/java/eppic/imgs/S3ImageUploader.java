package eppic.imgs;

import software.amazon.awssdk.auth.credentials.EnvironmentVariableCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.Closeable;
import java.io.File;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

/**
 * Uploads thumbnails to the same bucket and prefix of one or more S3 endpoints (the SeaweedFS of both coasts),
 * flat: one object per png, named after the file. Credentials come from the standard AWS_ACCESS_KEY_ID and
 * AWS_SECRET_ACCESS_KEY env vars, the same for all endpoints.
 */
public class S3ImageUploader implements Closeable {

    private final List<S3Client> clients = new ArrayList<>();
    private final List<String> endpoints;
    private final String bucket;
    private final String prefix;

    /**
     * @param endpoints the S3 endpoint urls
     * @param destination s3://bucket/prefix/, where the objects go
     */
    public S3ImageUploader(List<String> endpoints, String destination) {
        if (!destination.startsWith("s3://")) {
            throw new IllegalArgumentException("Destination must be an s3:// url: " + destination);
        }
        String path = destination.substring("s3://".length());
        int slash = path.indexOf('/');
        this.bucket = slash < 0 ? path : path.substring(0, slash);
        String p = slash < 0 ? "" : path.substring(slash + 1);
        this.prefix = p.isEmpty() || p.endsWith("/") ? p : p + "/";
        this.endpoints = endpoints;
        for (String endpoint : endpoints) {
            clients.add(S3Client.builder()
                    .endpointOverride(URI.create(endpoint))
                    // SeaweedFS ignores the region, but the sdk needs one
                    .region(Region.US_EAST_1)
                    .forcePathStyle(true)
                    // the default flexible checksums of recent sdks are not supported by all S3 implementations
                    .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                    .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                    // explicit, so that no http client has to be found through the service loader (the uber-jar
                    // doesn't merge META-INF/services)
                    .httpClient(UrlConnectionHttpClient.create())
                    .credentialsProvider(EnvironmentVariableCredentialsProvider.create())
                    .build());
        }
    }

    /**
     * Uploads the given files to every endpoint
     * @param files the png files
     * @throws software.amazon.awssdk.core.exception.SdkException if any upload fails
     */
    public void upload(List<File> files) {
        for (int i = 0; i < clients.size(); i++) {
            for (File f : files) {
                PutObjectRequest request = PutObjectRequest.builder()
                        .bucket(bucket)
                        .key(prefix + f.getName())
                        .contentType("image/png")
                        .build();
                clients.get(i).putObject(request, RequestBody.fromFile(f));
            }
        }
    }

    public String describe() {
        return "s3://" + bucket + "/" + prefix + " at " + String.join(", ", endpoints);
    }

    @Override
    public void close() {
        clients.forEach(S3Client::close);
    }
}
