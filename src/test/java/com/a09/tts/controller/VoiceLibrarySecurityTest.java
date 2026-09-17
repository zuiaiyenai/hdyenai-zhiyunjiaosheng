package com.a09.tts.controller;

import com.a09.tts.TestMediaFiles;
import com.a09.tts.auth.CurrentUser;
import com.a09.tts.auth.Role;
import com.a09.tts.api.AuthenticationException;
import com.a09.tts.api.PageResult;
import com.a09.tts.cleanup.PendingFileCleanupService;
import com.a09.tts.mapper.VoiceMapper;
import com.a09.tts.pojo.Voice;
import com.a09.tts.service.VoiceService;
import com.a09.tts.service.impl.VoiceServiceImpl;
import com.a09.tts.util.UploadUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.core.io.Resource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

class VoiceLibrarySecurityTest {

    @TempDir
    Path uploadRoot;

    @Test
    void noDbUploadPreviewAndDeleteUseServerGeneratedStorageKey() throws Exception {
        VoiceNoDbController controller = new VoiceNoDbController(uploadRoot.toString());
        MockHttpServletRequest owner = requestFor("alice");
        byte[] content = TestMediaFiles.wav();

        ResponseEntity<Voice> uploaded = controller.upload(
                "测试声音", "测试", false,
                new MockMultipartFile("file", "voice.wav", "audio/wav", content), owner);
        Voice voice = uploaded.getBody();

        assertEquals(HttpStatus.CREATED, uploaded.getStatusCode());
        assertTrue(voice != null);
        assertFalse(Path.of(voice.getFilePath()).isAbsolute());
        assertFalse(voice.getFilePath().contains(".."));
        assertEquals("local", voice.getStorageProvider());
        assertEquals((long) content.length, voice.getFileSize());
        assertTrue(voice.getChecksumSha256() != null);
        assertTrue(Files.isRegularFile(UploadUtils.resolveWithin(uploadRoot, voice.getFilePath())));
        ResponseEntity<Resource> ownerPreview = controller.preview(voice.getVoiceId(), owner);
        assertEquals(HttpStatus.OK, ownerPreview.getStatusCode());
        assertArrayEquals(content, bodyBytes(ownerPreview));

        MockHttpServletRequest otherUser = requestFor("bob");
        assertEquals(HttpStatus.FORBIDDEN,
                controller.preview(voice.getVoiceId(), otherUser).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,
                controller.delete(voice.getVoiceId(), otherUser).getStatusCode());
        Path stored = UploadUtils.resolveWithin(uploadRoot, voice.getFilePath());
        assertTrue(Files.exists(stored));

        assertEquals(HttpStatus.OK, controller.delete(voice.getVoiceId(), owner).getStatusCode());
        assertFalse(Files.exists(stored));
    }

    @Test
    void databaseControllerRejectsDeprecatedAddAndTraversalPreview() throws Exception {
        VoiceService service = mock(VoiceService.class);
        VoiceController controller = new VoiceController();
        ReflectionTestUtils.setField(controller, "voiceService", service);
        ReflectionTestUtils.setField(controller, "uploadDir", uploadRoot.toString());
        Voice voice = privateVoice(7, "alice", "../secret.wav");
        when(service.findReadableById(eq(7), any(CurrentUser.class))).thenReturn(voice);

        assertEquals(HttpStatus.GONE, controller.addVoice().getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND,
                controller.preview(7, requestFor("alice")).getStatusCode());
    }

    @Test
    void databaseListPushesBoundedWindowIntoService() {
        VoiceService service = mock(VoiceService.class);
        VoiceController controller = new VoiceController();
        ReflectionTestUtils.setField(controller, "voiceService", service);
        List<Voice> window = List.of(
                privateVoice(3, "alice", "3.wav"),
                privateVoice(2, "alice", "2.wav"),
                privateVoice(1, "alice", "1.wav"));
        when(service.findVisibleVoices(any(CurrentUser.class), eq(0), eq(3))).thenReturn(window);

        Object body = controller.listAllVoices(0, 2, requestFor("alice")).getBody();

        assertTrue(body instanceof PageResult<?>);
        PageResult<?> page = (PageResult<?>) body;
        assertEquals(2, page.content().size());
        assertTrue(page.hasNext());
        verify(service).findVisibleVoices(new CurrentUser(1, "alice", Role.USER), 0, 3);
    }

    @Test
    void databaseControllerRejectsUnauthorizedReadAndDeleteBeforeFileAccess() throws Exception {
        VoiceService service = mock(VoiceService.class);
        VoiceController controller = new VoiceController();
        ReflectionTestUtils.setField(controller, "voiceService", service);
        ReflectionTestUtils.setField(controller, "uploadDir", uploadRoot.toString());
        Voice voice = privateVoice(8, "alice", "../../outside.wav");
        when(service.findById(8)).thenReturn(voice);
        when(service.findReadableById(eq(8), any(CurrentUser.class)))
                .thenThrow(new AuthenticationException(HttpStatus.FORBIDDEN, "FORBIDDEN", "forbidden"));
        when(service.deleteVoiceById(eq(8), any(CurrentUser.class)))
                .thenThrow(new AuthenticationException(HttpStatus.FORBIDDEN, "FORBIDDEN", "forbidden"));

        MockHttpServletRequest otherUser = requestFor("bob");
        org.junit.jupiter.api.Assertions.assertThrows(AuthenticationException.class,
                () -> controller.preview(8, otherUser));
        org.junit.jupiter.api.Assertions.assertThrows(AuthenticationException.class,
                () -> controller.deleteVoice(8, otherUser));
        verify(service).deleteVoiceById(eq(8), any(CurrentUser.class));
    }

    @Test
    void previewReturnsNotFoundWhenStoredFileDoesNotExist() throws Exception {
        VoiceService service = mock(VoiceService.class);
        VoiceController controller = new VoiceController();
        ReflectionTestUtils.setField(controller, "voiceService", service);
        ReflectionTestUtils.setField(controller, "uploadDir", uploadRoot.toString());
        when(service.findReadableById(eq(9), any(CurrentUser.class)))
                .thenReturn(privateVoice(9, "alice", "missing.wav"));

        assertEquals(HttpStatus.NOT_FOUND,
                controller.preview(9, requestFor("alice")).getStatusCode());
    }

    @Test
    void previewRelocatesPublicLegacyPaths() throws Exception {
        byte[] content = TestMediaFiles.wav();
        Path relocated = Files.write(uploadRoot.resolve("library-female-calm.mp3"), content);
        Path previousProject = uploadRoot.resolveSibling("previous-project");
        Voice voice = privateVoice(13, "system",
                previousProject.resolve("uploads/voice_samples").resolve(relocated.getFileName())
                        .toAbsolutePath().toString());
        voice.setPublicVisible(true);
        VoiceService service = mock(VoiceService.class);
        VoiceController controller = new VoiceController();
        ReflectionTestUtils.setField(controller, "voiceService", service);
        ReflectionTestUtils.setField(controller, "uploadDir", uploadRoot.toString());
        when(service.findReadableById(eq(13), any(CurrentUser.class))).thenReturn(voice);

        ResponseEntity<Resource> response = controller.preview(13, requestFor("alice"));

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertArrayEquals(content, bodyBytes(response));

        voice.setFilePath("uploads/voice_samples/" + relocated.getFileName());
        response = controller.preview(13, requestFor("alice"));
        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertArrayEquals(content, bodyBytes(response));

        voice.setPublicVisible(false);
        assertEquals(HttpStatus.NOT_FOUND,
                controller.preview(13, requestFor("system")).getStatusCode());
    }

    @Test
    void databaseDeleteNeverDeletesOutsideUploadRoot() throws Exception {
        Path nestedRoot = Files.createDirectory(uploadRoot.resolve("voices"));
        Path outside = Files.write(uploadRoot.resolve("protected.wav"), new byte[]{5});
        Voice voice = privateVoice(10, "alice", outside.toString());
        VoiceMapper mapper = mock(VoiceMapper.class);
        when(mapper.findVoiceById(10)).thenReturn(voice);
        when(mapper.deleteVoiceById(10)).thenReturn(1);
        VoiceServiceImpl service = new VoiceServiceImpl();
        PendingFileCleanupService cleanup = mock(PendingFileCleanupService.class);
        ReflectionTestUtils.setField(service, "voiceMapper", mapper);
        ReflectionTestUtils.setField(service, "pendingFileCleanupService", cleanup);

        assertEquals(1, service.deleteVoiceById(10, currentUser("alice")));
        assertTrue(Files.exists(outside));
        verify(mapper).deleteVoiceById(10);
        verify(cleanup).deleteOrEnqueue(PendingFileCleanupService.VOICE_STORAGE, outside.toString());
    }

    @Test
    void databaseDeleteRunsFileCleanupOnlyAfterDatabaseDeleteSucceeds() {
        Voice voice = privateVoice(11, "alice", "alice/voice.wav");
        VoiceMapper mapper = mock(VoiceMapper.class);
        PendingFileCleanupService cleanup = mock(PendingFileCleanupService.class);
        when(mapper.findVoiceById(11)).thenReturn(voice);
        when(mapper.deleteVoiceById(11)).thenReturn(1);
        VoiceServiceImpl service = new VoiceServiceImpl();
        ReflectionTestUtils.setField(service, "voiceMapper", mapper);
        ReflectionTestUtils.setField(service, "pendingFileCleanupService", cleanup);

        assertEquals(1, service.deleteVoiceById(11, currentUser("alice")));
        var order = inOrder(mapper, cleanup);
        order.verify(mapper).deleteVoiceById(11);
        order.verify(cleanup).deleteOrEnqueue(
                PendingFileCleanupService.VOICE_STORAGE, "alice/voice.wav");

        VoiceMapper failingMapper = mock(VoiceMapper.class);
        when(failingMapper.findVoiceById(11)).thenReturn(voice);
        when(failingMapper.deleteVoiceById(11)).thenThrow(new IllegalStateException("db unavailable"));
        VoiceServiceImpl failingService = new VoiceServiceImpl();
        ReflectionTestUtils.setField(failingService, "voiceMapper", failingMapper);
        ReflectionTestUtils.setField(failingService, "pendingFileCleanupService", cleanup);

        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> failingService.deleteVoiceById(11, currentUser("alice")));
        verify(cleanup, org.mockito.Mockito.times(1)).deleteOrEnqueue(
                PendingFileCleanupService.VOICE_STORAGE, "alice/voice.wav");
    }

    @Test
    void databaseDeleteDefersFileCleanupUntilTransactionCommit() {
        Voice voice = privateVoice(12, "alice", "alice/transaction.wav");
        VoiceMapper mapper = mock(VoiceMapper.class);
        PendingFileCleanupService cleanup = mock(PendingFileCleanupService.class);
        when(mapper.findVoiceById(12)).thenReturn(voice);
        when(mapper.deleteVoiceById(12)).thenReturn(1);
        VoiceServiceImpl service = new VoiceServiceImpl();
        ReflectionTestUtils.setField(service, "voiceMapper", mapper);
        ReflectionTestUtils.setField(service, "pendingFileCleanupService", cleanup);

        TransactionSynchronizationManager.initSynchronization();
        try {
            assertEquals(1, service.deleteVoiceById(12, currentUser("alice")));
            verify(cleanup, never()).deleteOrEnqueue(
                    PendingFileCleanupService.VOICE_STORAGE, "alice/transaction.wav");

            for (TransactionSynchronization synchronization
                    : TransactionSynchronizationManager.getSynchronizations()) {
                synchronization.afterCommit();
            }
            verify(cleanup).deleteOrEnqueue(
                    PendingFileCleanupService.VOICE_STORAGE, "alice/transaction.wav");
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void serviceOwnershipAllowsOwnerAndAdminButRejectsOtherUser() {
        Voice voice = privateVoice(21, "alice", "alice/voice.wav");
        Voice incoming = privateVoice(21, "alice", "alice/voice.wav");
        VoiceMapper mapper = mock(VoiceMapper.class);
        when(mapper.findVoiceById(21)).thenReturn(voice);
        when(mapper.updateVoiceSample(incoming)).thenReturn(1);
        VoiceServiceImpl service = new VoiceServiceImpl();
        ReflectionTestUtils.setField(service, "voiceMapper", mapper);

        assertEquals(voice, service.findReadableById(21, currentUser("alice")));
        org.junit.jupiter.api.Assertions.assertThrows(AuthenticationException.class,
                () -> service.updateVoiceSample(incoming, currentUser("bob")));
        assertEquals(1, service.updateVoiceSample(incoming,
                new CurrentUser(99, "admin-role", Role.ADMIN)));
    }

    private Voice privateVoice(int id, String owner, String filePath) {
        Voice voice = new Voice();
        voice.setVoiceId(id);
        voice.setOwnerUsername(owner);
        voice.setOwnerUserId("alice".equals(owner) ? 1 : null);
        voice.setPublicVisible(false);
        voice.setFilePath(filePath);
        voice.setMimeType("audio/wav");
        return voice;
    }

    private MockHttpServletRequest requestFor(String username) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute("username", username);
        request.setAttribute(CurrentUser.REQUEST_ATTRIBUTE, currentUser(username));
        return request;
    }

    private CurrentUser currentUser(String username) {
        int userId = "alice".equals(username) ? 1 : "bob".equals(username) ? 2 : 99;
        Role role = "admin-role".equals(username) ? Role.ADMIN : Role.USER;
        return new CurrentUser(userId, username, role);
    }

    private byte[] bodyBytes(ResponseEntity<Resource> response) throws Exception {
        try (var input = response.getBody().getInputStream()) {
            return input.readAllBytes();
        }
    }
}
