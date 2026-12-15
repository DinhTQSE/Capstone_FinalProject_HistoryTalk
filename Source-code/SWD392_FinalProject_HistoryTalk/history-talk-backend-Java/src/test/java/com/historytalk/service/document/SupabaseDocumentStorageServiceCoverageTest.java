package com.historytalk.service.document;

import com.historytalk.entity.enums.EntityType;
import com.historytalk.exception.InvalidRequestException;
import com.historytalk.exception.SystemException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class SupabaseDocumentStorageServiceCoverageTest {

    private static final String BASE_URL = "https://demo.supabase.co";
    private static final String SERVICE_KEY = "test-service-role-key";
    private static final String BUCKET = "documents";

    private MockRestServiceServer server;
    private SupabaseDocumentStorageService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).ignoreExpectOrder(true).build();
        service = new SupabaseDocumentStorageService(BASE_URL + "///", SERVICE_KEY, " " + BUCKET + " ", builder);
    }

    @Test
    void constructorDefaultsBucketWhenNull() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer.bindTo(builder).build();
        SupabaseDocumentStorageService defaultBucketService =
                new SupabaseDocumentStorageService(BASE_URL, SERVICE_KEY, null, builder);

        assertThat(defaultBucketService.buildPublicUrl("folder/doc.pdf"))
                .isEqualTo(BASE_URL + "/storage/v1/object/public/documents/folder/doc.pdf");
    }

    // ── uploadPdf & validatePdf ─────────────────────────────────────────────

    @Test
    void uploadPdfUploadsValidPdfAndReturnsObjectPath() {
        UUID entityId = UUID.randomUUID();
        UUID docId = UUID.randomUUID();
        String expectedPath = "character/" + entityId + "/" + docId + ".pdf";
        MockMultipartFile file = new MockMultipartFile(
                "file", "History.PDF", "application/pdf", "%PDF-1.4 content".getBytes(StandardCharsets.UTF_8));

        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/" + expectedPath))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer " + SERVICE_KEY))
                .andExpect(header("apikey", SERVICE_KEY))
                .andExpect(header("x-upsert", "true"))
                .andRespond(withSuccess());

        UploadedDocumentFile uploaded = service.uploadPdf(EntityType.CHARACTER, entityId, docId, file);

        assertThat(uploaded.objectPath()).isEqualTo(expectedPath);
        server.verify();
    }

    @Test
    void uploadPdfAllowsNullOrBlankContentType() {
        UUID entityId = UUID.randomUUID();
        UUID docId = UUID.randomUUID();
        String expectedPath = "context/" + entityId + "/" + docId + ".pdf";
        MockMultipartFile file = new MockMultipartFile(
                "file", "lesson.pdf", "", "%PDF-1.4".getBytes(StandardCharsets.UTF_8));

        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/" + expectedPath))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess());

        UploadedDocumentFile uploaded = service.uploadPdf(EntityType.CONTEXT, entityId, docId, file);
        assertThat(uploaded.objectPath()).isEqualTo(expectedPath);
        server.verify();
    }

    @Test
    void uploadPdfRejectsNullOrEmptyFile() {
        UUID entityId = UUID.randomUUID();
        UUID docId = UUID.randomUUID();
        MockMultipartFile empty = new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[0]);

        assertThatThrownBy(() -> service.uploadPdf(EntityType.CHARACTER, entityId, docId, null))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("không được để trống");

        assertThatThrownBy(() -> service.uploadPdf(EntityType.CHARACTER, entityId, docId, empty))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("không được để trống");
    }

    @Test
    void uploadPdfRejectsOversizedFile() {
        MultipartFile largeFile = mock(MultipartFile.class);
        when(largeFile.isEmpty()).thenReturn(false);
        when(largeFile.getSize()).thenReturn(51L * 1024 * 1024);

        assertThatThrownBy(() -> service.uploadPdf(EntityType.CHARACTER, UUID.randomUUID(), UUID.randomUUID(), largeFile))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("50MB");
    }

    @Test
    void uploadPdfRejectsNonPdfFilenameOrNullFilename() {
        MockMultipartFile txtFile = new MockMultipartFile("file", "notes.txt", "application/pdf", "abc".getBytes());
        MultipartFile nullNameFile = mock(MultipartFile.class);
        when(nullNameFile.isEmpty()).thenReturn(false);
        when(nullNameFile.getSize()).thenReturn(10L);
        when(nullNameFile.getOriginalFilename()).thenReturn(null);

        assertThatThrownBy(() -> service.uploadPdf(EntityType.CHARACTER, UUID.randomUUID(), UUID.randomUUID(), txtFile))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining(".pdf");

        assertThatThrownBy(() -> service.uploadPdf(EntityType.CHARACTER, UUID.randomUUID(), UUID.randomUUID(), nullNameFile))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining(".pdf");
    }

    @Test
    void uploadPdfRejectsInvalidContentType() {
        MockMultipartFile wrongMime = new MockMultipartFile("file", "book.pdf", "text/plain", "abc".getBytes());

        assertThatThrownBy(() -> service.uploadPdf(EntityType.CHARACTER, UUID.randomUUID(), UUID.randomUUID(), wrongMime))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("application/pdf");
    }

    @Test
    void uploadPdfWrapsIOExceptionAsSystemException() throws Exception {
        MultipartFile brokenFile = mock(MultipartFile.class);
        when(brokenFile.isEmpty()).thenReturn(false);
        when(brokenFile.getSize()).thenReturn(10L);
        when(brokenFile.getOriginalFilename()).thenReturn("ok.pdf");
        when(brokenFile.getContentType()).thenReturn("application/pdf");
        when(brokenFile.getBytes()).thenThrow(new IOException("disk read error"));

        assertThatThrownBy(() -> service.uploadPdf(EntityType.CHARACTER, UUID.randomUUID(), UUID.randomUUID(), brokenFile))
                .isInstanceOf(SystemException.class)
                .hasMessageContaining("Không thể đọc file PDF");
    }

    @Test
    void uploadPdfWrapsRestClientExceptionAsSystemException() {
        UUID entityId = UUID.randomUUID();
        UUID docId = UUID.randomUUID();
        MockMultipartFile file = new MockMultipartFile("file", "ok.pdf", "application/pdf", "pdf".getBytes());

        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/character/" + entityId + "/" + docId + ".pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());

        assertThatThrownBy(() -> service.uploadPdf(EntityType.CHARACTER, entityId, docId, file))
                .isInstanceOf(SystemException.class)
                .hasMessageContaining("Không thể tải file PDF lên Supabase");
    }

    // ── downloadPdf ─────────────────────────────────────────────────────────

    @Test
    void downloadPdfStripsBucketPrefixAndReturnsBytes() {
        byte[] pdfBytes = "%PDF-1.7".getBytes(StandardCharsets.UTF_8);
        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/character/a/b.pdf"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(pdfBytes, MediaType.APPLICATION_PDF));

        DownloadedDocumentFile downloaded = service.downloadPdf(BUCKET + "/character/a/b.pdf");

        assertThat(downloaded.bytes()).isEqualTo(pdfBytes);
        assertThat(downloaded.contentType()).isEqualTo(MediaType.APPLICATION_PDF_VALUE);
        server.verify();
    }

    @Test
    void downloadPdfThrowsWhenResponseBodyIsEmpty() {
        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/character/empty.pdf"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(new byte[0], MediaType.APPLICATION_PDF));

        assertThatThrownBy(() -> service.downloadPdf("character/empty.pdf"))
                .isInstanceOf(SystemException.class)
                .hasMessageContaining("trống");
    }

    @Test
    void downloadPdfWrapsRestClientException() {
        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/character/missing.pdf"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withServerError());

        assertThatThrownBy(() -> service.downloadPdf("character/missing.pdf"))
                .isInstanceOf(SystemException.class)
                .hasMessageContaining("Không thể tải file PDF từ Supabase");
    }

    // ── createSignedPdfUrl ──────────────────────────────────────────────────

    @Test
    void createSignedPdfUrlHandlesStoragePrefixAndDownloadParamWithExistingQuery() {
        server.expect(requestTo(BASE_URL + "/storage/v1/object/sign/" + BUCKET + "/a/b.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(
                        "{\"signedURL\":\"/storage/v1/object/sign/documents/a/b.pdf?token=abc\"}",
                        MediaType.APPLICATION_JSON));

        DocumentPdfUrl result = service.createSignedPdfUrl(BUCKET + "/a/b.pdf", 300L, "tai lieu.pdf");

        assertThat(result.url()).isEqualTo(BASE_URL + "/storage/v1/object/sign/documents/a/b.pdf?token=abc&download=tai+lieu.pdf");
        assertThat(result.expiresIn()).isEqualTo(300L);
        server.verify();
    }

    @Test
    void createSignedPdfUrlHandlesObjectPrefixAndNoQueryDownloadParam() {
        server.expect(requestTo(BASE_URL + "/storage/v1/object/sign/" + BUCKET + "/a/b.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(
                        "{\"signedURL\":\"/object/sign/documents/a/b.pdf\"}",
                        MediaType.APPLICATION_JSON));

        DocumentPdfUrl result = service.createSignedPdfUrl("a/b.pdf", 600L, "file.pdf");

        assertThat(result.url()).isEqualTo(BASE_URL + "/storage/v1/object/sign/documents/a/b.pdf?download=file.pdf");
        server.verify();
    }

    @Test
    void createSignedPdfUrlHandlesRootRelativeAndAbsoluteUrlsWithoutDownloadParam() {
        server.expect(requestTo(BASE_URL + "/storage/v1/object/sign/" + BUCKET + "/a/rel.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"signedURL\":\"/custom/path\"}", MediaType.APPLICATION_JSON));

        DocumentPdfUrl rel = service.createSignedPdfUrl("a/rel.pdf", 60L, null);
        assertThat(rel.url()).isEqualTo(BASE_URL + "/custom/path");

        server.reset();
        server.expect(requestTo(BASE_URL + "/storage/v1/object/sign/" + BUCKET + "/a/abs.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"signedURL\":\"https://cdn.example.com/abs.pdf\"}", MediaType.APPLICATION_JSON));

        DocumentPdfUrl abs = service.createSignedPdfUrl("a/abs.pdf", 60L, "   ");
        assertThat(abs.url()).isEqualTo("https://cdn.example.com/abs.pdf");
        server.verify();
    }

    @Test
    void createSignedPdfUrlThrowsOnBlankResponseOrServerError() {
        server.expect(requestTo(BASE_URL + "/storage/v1/object/sign/" + BUCKET + "/a/blank.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"signedURL\":\"\"}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> service.createSignedPdfUrl("a/blank.pdf", 60L, null))
                .isInstanceOf(SystemException.class)
                .hasMessageContaining("không trả về URL PDF có chữ ký");

        server.reset();
        server.expect(requestTo(BASE_URL + "/storage/v1/object/sign/" + BUCKET + "/a/err.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());

        assertThatThrownBy(() -> service.createSignedPdfUrl("a/err.pdf", 60L, null))
                .isInstanceOf(SystemException.class)
                .hasMessageContaining("Không thể tạo URL PDF có chữ ký");
    }

    // ── generatePresignedUploadUrl ──────────────────────────────────────────

    @Test
    void generatePresignedUploadUrlResolvesStoragePrefixAndSignedUrlFallback() {
        server.expect(ExpectedCount.twice(), requestTo(BASE_URL + "/storage/v1/object/upload/sign/" + BUCKET + "/folder/doc.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"url\":\"/storage/v1/object/upload/sign/documents/folder/doc.pdf?t=1\"}", MediaType.APPLICATION_JSON));

        String url1 = service.generatePresignedUploadUrl(BUCKET + "/folder/doc.pdf", "application/pdf", 300L);
        assertThat(url1).isEqualTo(BASE_URL + "/storage/v1/object/upload/sign/documents/folder/doc.pdf?t=1");

        server.reset();
        server.expect(ExpectedCount.twice(), requestTo(BASE_URL + "/storage/v1/object/upload/sign/" + BUCKET + "/folder/doc2.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"signedUrl\":\"/upload/doc2\"}", MediaType.APPLICATION_JSON));

        String url2 = service.generatePresignedUploadUrl("folder/doc2.pdf", "application/pdf", 300L);
        assertThat(url2).isEqualTo(BASE_URL + "/upload/doc2");

        server.reset();
        server.expect(ExpectedCount.twice(), requestTo(BASE_URL + "/storage/v1/object/upload/sign/" + BUCKET + "/folder/doc3.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"url\":\"https://direct.example.com/upload\"}", MediaType.APPLICATION_JSON));

        String url3 = service.generatePresignedUploadUrl("folder/doc3.pdf", "application/pdf", 300L);
        assertThat(url3).isEqualTo("https://direct.example.com/upload");
        server.verify();
    }

    @Test
    void generatePresignedUploadUrlThrowsOnBlankUrlOrServerError() {
        server.expect(ExpectedCount.twice(), requestTo(BASE_URL + "/storage/v1/object/upload/sign/" + BUCKET + "/folder/blank.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"url\":\"\"}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> service.generatePresignedUploadUrl("folder/blank.pdf", "application/pdf", 300L))
                .isInstanceOf(SystemException.class)
                .hasMessageContaining("presigned upload URL");

        server.reset();
        server.expect(requestTo(BASE_URL + "/storage/v1/object/upload/sign/" + BUCKET + "/folder/err.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());

        assertThatThrownBy(() -> service.generatePresignedUploadUrl("folder/err.pdf", "application/pdf", 300L))
                .isInstanceOf(SystemException.class)
                .hasMessageContaining("Không thể tạo presigned upload URL");
    }

    // ── createSignedUrl ─────────────────────────────────────────────────────

    @Test
    void createSignedUrlResolvesPrefixesAndHandlesErrors() {
        server.expect(requestTo(BASE_URL + "/storage/v1/object/sign/" + BUCKET + "/f/1.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"signedURL\":\"/storage/v1/sign/1\"}", MediaType.APPLICATION_JSON));
        assertThat(service.createSignedUrl(BUCKET + "/f/1.pdf", 120L)).isEqualTo(BASE_URL + "/storage/v1/sign/1");

        server.reset();
        server.expect(requestTo(BASE_URL + "/storage/v1/object/sign/" + BUCKET + "/f/2.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"signedURL\":\"/other/2\"}", MediaType.APPLICATION_JSON));
        assertThat(service.createSignedUrl("f/2.pdf", 120L)).isEqualTo(BASE_URL + "/other/2");

        server.reset();
        server.expect(requestTo(BASE_URL + "/storage/v1/object/sign/" + BUCKET + "/f/3.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"signedURL\":\"https://cdn.example.com/3\"}", MediaType.APPLICATION_JSON));
        assertThat(service.createSignedUrl("f/3.pdf", 120L)).isEqualTo("https://cdn.example.com/3");

        server.reset();
        server.expect(requestTo(BASE_URL + "/storage/v1/object/sign/" + BUCKET + "/f/4.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"signedURL\":\"\"}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> service.createSignedUrl("f/4.pdf", 120L))
                .isInstanceOf(SystemException.class)
                .hasMessageContaining("không trả về signed URL");

        server.reset();
        server.expect(requestTo(BASE_URL + "/storage/v1/object/sign/" + BUCKET + "/f/5.pdf"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());
        assertThatThrownBy(() -> service.createSignedUrl("f/5.pdf", 120L))
                .isInstanceOf(SystemException.class)
                .hasMessageContaining("Không thể tạo signed URL");
    }

    // ── deleteFile & uploadFile & buildPublicUrl ────────────────────────────

    @Test
    void deleteFileStripsBucketAndWrapsServerError() {
        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/a/del.pdf"))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withSuccess());

        service.deleteFile(BUCKET + "/a/del.pdf");
        server.verify();

        server.reset();
        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/a/err.pdf"))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withServerError());

        assertThatThrownBy(() -> service.deleteFile("a/err.pdf"))
                .isInstanceOf(SystemException.class)
                .hasMessageContaining("Không thể xóa file");
    }

    @Test
    void uploadFileUploadsStreamAndWrapsServerError() throws Exception {
        byte[] data = "hello".getBytes(StandardCharsets.UTF_8);
        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/raw/file.txt"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-upsert", "true"))
                .andRespond(withSuccess());

        service.uploadFile(BUCKET + "/raw/file.txt", new ByteArrayInputStream(data), "text/plain", data.length);
        server.verify();

        server.reset();
        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/raw/fail.txt"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());

        assertThatThrownBy(() -> service.uploadFile("raw/fail.txt", new ByteArrayInputStream(data), "text/plain", data.length))
                .isInstanceOf(SystemException.class)
                .hasMessageContaining("Không thể tải file lên Supabase");
    }

    @Test
    void buildPublicUrlStripsBucketPrefix() {
        assertThat(service.buildPublicUrl(BUCKET + "/img/a.png"))
                .isEqualTo(BASE_URL + "/storage/v1/object/public/" + BUCKET + "/img/a.png");
        assertThat(service.buildPublicUrl("img/b.png"))
                .isEqualTo(BASE_URL + "/storage/v1/object/public/" + BUCKET + "/img/b.png");
    }

    // ── uploadHistoricalImage ───────────────────────────────────────────────

    @Test
    void uploadHistoricalImageHandlesNullEmptyStagingPublishedAndFailure() {
        assertThat(service.uploadHistoricalImage(null, "png")).isNull();
        assertThat(service.uploadHistoricalImage(new byte[0], "png")).isNull();

        server.expect(requestTo(org.hamcrest.Matchers.startsWith(BASE_URL + "/storage/v1/object/" + BUCKET + "/staging/historical-images/")))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess());

        String stagingUrl = service.uploadHistoricalImage(new byte[]{1, 2, 3}, "PNG");
        assertThat(stagingUrl).startsWith("/historical-images/staging/").endsWith(".png");

        server.reset();
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(BASE_URL + "/storage/v1/object/" + BUCKET + "/published/historical-images/")))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess());

        String publishedUrl = service.uploadHistoricalImage(new byte[]{4, 5}, "  ", false);
        assertThat(publishedUrl).startsWith("/historical-images/published/").endsWith(".jpg");

        server.reset();
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(BASE_URL + "/storage/v1/object/" + BUCKET + "/staging/historical-images/")))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());

        assertThat(service.uploadHistoricalImage(new byte[]{6, 7}, "jpg", true)).isNull();
        server.verify();
    }

    // ── moveFile & commitStagingImages ──────────────────────────────────────

    @Test
    void moveFileSucceedsAndWrapsFailure() {
        server.expect(requestTo(BASE_URL + "/storage/v1/object/move"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess());

        service.moveFile(BUCKET + "/staging/a.png", BUCKET + "/published/a.png");
        server.verify();

        server.reset();
        server.expect(requestTo(BASE_URL + "/storage/v1/object/move"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());

        assertThatThrownBy(() -> service.moveFile("staging/b.png", "published/b.png"))
                .isInstanceOf(SystemException.class)
                .hasMessageContaining("Không thể chuyển ảnh tư liệu");
    }

    @Test
    void commitStagingImagesSkipsWhenNoStagingUrls() {
        assertThat(service.commitStagingImages(null)).isNull();
        assertThat(service.commitStagingImages("   ")).isEqualTo("   ");
        assertThat(service.commitStagingImages("Plain markdown without images"))
                .isEqualTo("Plain markdown without images");
    }

    @Test
    void commitStagingImagesMovesUniqueFilesAndRewritesContent() {
        String content = "![map](/historical-images/staging/map-1.png) and "
                + "![dup](/historical-images/staging/map-1.png) and "
                + "https://demo.supabase.co/storage/v1/object/public/documents/staging/historical-images/photo_2.jpg";

        server.expect(ExpectedCount.times(2), requestTo(BASE_URL + "/storage/v1/object/move"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess());

        String committed = service.commitStagingImages(content);

        assertThat(committed)
                .contains("/historical-images/published/map-1.png")
                .contains("published/historical-images/photo_2.jpg")
                .doesNotContain("staging");
        server.verify();
    }

    @Test
    void commitStagingImagesThrowsInvalidRequestWhenMoveFails() {
        String content = "![expired](/historical-images/staging/expired.png)";

        server.expect(requestTo(BASE_URL + "/storage/v1/object/move"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());

        assertThatThrownBy(() -> service.commitStagingImages(content))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessageContaining("Có 1 hình ảnh tư liệu đã hết hạn");
    }

    // ── deleteDocumentStorageAssets & safeDeleteStorageObject ───────────────

    @Test
    void deleteDocumentStorageAssetsDeletesPdfAndReferencedImagesBestEffort() {
        String fileUrl = BASE_URL + "/storage/v1/object/public/" + BUCKET + "/character/doc1.pdf?download=1";
        String content = "![a](/historical-images/staging/s1.png) ![b](published/historical-images/p1.jpg)";

        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/character/doc1.pdf"))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withSuccess());
        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/staging/historical-images/s1.png"))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withSuccess());
        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/published/historical-images/p1.jpg"))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withServerError()); // best-effort must not throw

        assertThatCode(() -> service.deleteDocumentStorageAssets(fileUrl, content)).doesNotThrowAnyException();
        server.verify();
    }

    @Test
    void safeDeleteStorageObjectHandlesNullBlankExternalAndRelativePaths() {
        service.safeDeleteStorageObject(null);
        service.safeDeleteStorageObject("   ");
        service.safeDeleteStorageObject("https://external.example.com/file.pdf");
        service.safeDeleteStorageObject("http://external.example.com/file.pdf");

        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/character/rel.pdf"))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withSuccess());

        service.safeDeleteStorageObject("character/rel.pdf?v=2");
        server.verify();
    }

    // ── purgeExpiredStagingObjects ──────────────────────────────────────────

    @Test
    void purgeExpiredStagingObjectsReturnsZeroForInvalidArgsOrEmptyList() {
        assertThat(service.purgeExpiredStagingObjects(null, Duration.ofHours(1))).isZero();
        assertThat(service.purgeExpiredStagingObjects("  ", Duration.ofHours(1))).isZero();
        assertThat(service.purgeExpiredStagingObjects("staging/historical-images", null)).isZero();

        server.expect(requestTo(BASE_URL + "/storage/v1/object/list/" + BUCKET))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(service.purgeExpiredStagingObjects("/staging/historical-images/", Duration.ofHours(1))).isZero();
        server.verify();
    }

    @Test
    void purgeExpiredStagingObjectsDeletesOnlyExpiredValidObjects() {
        String expiredInstant = Instant.now().minus(Duration.ofHours(3)).toString();
        String expiredOffset = "2020-01-01T00:00:00+07:00";
        String freshInstant = Instant.now().toString();

        String json = "["
                + "{\"name\":\".emptyFolderPlaceholder\",\"id\":\"1\",\"created_at\":\"" + expiredInstant + "\"},"
                + "{\"name\":\"\",\"id\":\"2\",\"created_at\":\"" + expiredInstant + "\"},"
                + "{\"name\":\"no-date.png\",\"id\":\"3\",\"created_at\":\"\"},"
                + "{\"name\":\"bad-date.png\",\"id\":\"4\",\"created_at\":\"not-a-timestamp\"},"
                + "{\"name\":\"fresh.png\",\"id\":\"5\",\"created_at\":\"" + freshInstant + "\"},"
                + "{\"name\":\"old1.jpg\",\"id\":\"6\",\"created_at\":\"" + expiredInstant + "\"},"
                + "{\"name\":\"staging/historical-images/old2.png\",\"id\":\"7\",\"created_at\":\"" + expiredOffset + "\"},"
                + "{\"name\":\"fail-del.png\",\"id\":\"8\",\"created_at\":\"" + expiredInstant + "\"}"
                + "]";

        server.expect(requestTo(BASE_URL + "/storage/v1/object/list/" + BUCKET))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/staging/historical-images/old1.jpg"))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withSuccess());

        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/staging/historical-images/old2.png"))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withSuccess());

        server.expect(requestTo(BASE_URL + "/storage/v1/object/" + BUCKET + "/staging/historical-images/fail-del.png"))
                .andExpect(method(HttpMethod.DELETE))
                .andRespond(withServerError());

        int purged = service.purgeExpiredStagingObjects("staging/historical-images", Duration.ofHours(1));

        assertThat(purged).isEqualTo(2);
        server.verify();
    }

    @Test
    void purgeExpiredStagingObjectsReturnsZeroWhenListApiFails() {
        server.expect(requestTo(BASE_URL + "/storage/v1/object/list/" + BUCKET))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withServerError());

        assertThat(service.purgeExpiredStagingObjects("staging/historical-images", Duration.ofHours(1))).isZero();
        server.verify();
    }
}
