package com.a09.tts.service.impl;

import com.a09.tts.api.AuthenticationException;
import com.a09.tts.auth.CurrentUser;
import com.a09.tts.cleanup.PendingFileCleanupService;
import com.a09.tts.mapper.VoiceMapper;
import com.a09.tts.pojo.Voice;
import com.a09.tts.service.VoiceService;
import com.a09.tts.storage.ObjectStorageKeys;
import com.a09.tts.storage.ObjectStorageService;
import com.a09.tts.storage.StoredObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;
import com.a09.tts.security.UploadSecurityService;
import com.a09.tts.security.UploadSecurityService.Type;
import org.springframework.web.multipart.MultipartFile;

@Service
@Profile("!nodb")
public class VoiceServiceImpl implements VoiceService {

    @Autowired
    private VoiceMapper voiceMapper;

    @Autowired
    private UploadSecurityService uploadSecurity;

    @Autowired
    private ObjectStorageService objectStorage;

    @Autowired
    private PendingFileCleanupService pendingFileCleanupService;

    public List<Voice> findVisibleVoiceByName(
            String voiceName, CurrentUser currentUser, int offset, int limit) {
        return voiceMapper.findVisibleVoiceByName(
                voiceName, currentUser.username(), currentUser.userId(), currentUser.isAdmin(), offset, limit);
    }

    @Cacheable(value = "voiceList", key = "#currentUser.userId() + ':' + #currentUser.role() + ':' + #offset + ':' + #limit")
    public List<Voice> findVisibleVoices(CurrentUser currentUser, int offset, int limit) {
        return voiceMapper.findVisibleVoices(
                currentUser.username(), currentUser.userId(), currentUser.isAdmin(), offset, limit);
    }

    @Caching(evict = {
            @CacheEvict(value = "voiceList", allEntries = true),
            @CacheEvict(value = "voiceById", key = "#voiceId")
    })
    @Transactional
    public int deleteVoiceById(int voiceId, CurrentUser currentUser) {
        Voice voice = voiceMapper.findVoiceById(voiceId);
        requireManage(voice, currentUser);
        int deleted = voiceMapper.deleteVoiceById(voiceId);
        if (deleted == 1 && voice != null && voice.getFilePath() != null) {
            String storageType = voice.getObjectKey() == null
                    ? PendingFileCleanupService.VOICE_STORAGE
                    : PendingFileCleanupService.VOICE_OBJECT_STORAGE;
            String storageKey = voice.getObjectKey() == null
                    ? voice.getFilePath() : voice.getObjectKey();
            Runnable cleanup = () -> pendingFileCleanupService.deleteOrEnqueue(
                    storageType, storageKey);
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(
                        new TransactionSynchronization() {
                            @Override
                            public void afterCommit() {
                                cleanup.run();
                            }
                        });
            } else {
                cleanup.run();
            }
        }
        return deleted;
    }

    @Caching(evict = {
            @CacheEvict(value = "voiceList", allEntries = true),
            @CacheEvict(value = "voiceById", key = "#voice.voiceId")
    })
    public int updateVoiceSample(Voice voice, CurrentUser currentUser) {
        requireManage(voiceMapper.findVoiceById(voice.getVoiceId()), currentUser);
        return voiceMapper.updateVoiceSample(voice);
    }

    @Caching(evict = {
            @CacheEvict(value = "voiceList", allEntries = true),
            @CacheEvict(value = "voiceById", allEntries = true)
    })
    public Voice upload(String name, String scene, boolean publicVisible,
                        CurrentUser currentUser, MultipartFile file)
            throws Exception {
        uploadSecurity.validate(file, Type.AUDIO);
        Long usedBytes = voiceMapper.sumStoredBytesByOwner(currentUser.userId(), currentUser.username());
        uploadSecurity.ensureQuota(usedBytes == null ? 0 : usedBytes, file.getSize());
        String key = ObjectStorageKeys.voiceSample(currentUser.username(), file.getOriginalFilename());
        String checksum = uploadSecurity.sha256(file);
        StoredObject stored;
        try (var input = file.getInputStream()) {
            stored = objectStorage.store(
                    key, input, file.getSize(), file.getContentType(), checksum);
        }
        Voice voice = new Voice();
        voice.setVoiceName(name);
        voice.setApplicationScene(scene);
        voice.setFilePath(stored.objectKey());
        voice.setObjectKey(stored.objectKey());
        voice.setStorageProvider(stored.provider());
        voice.setStorageBucket(stored.bucket());
        voice.setMimeType(stored.contentType());
        voice.setFileSize(stored.size());
        voice.setChecksumSha256(stored.checksumSha256());
        voice.setPublicVisible(publicVisible);
        voice.setOwnerUsername(currentUser.username());
        voice.setOwnerUserId(currentUser.userId());
        try {
            voiceMapper.addVoiceSample(voice);
            return voice;
        } catch (Exception exception) {
            pendingFileCleanupService.deleteOrEnqueue(
                    PendingFileCleanupService.VOICE_OBJECT_STORAGE, voice.getObjectKey());
            throw exception;
        }
    }

    @Cacheable(value = "voiceById", key = "#voiceId", unless = "#result == null")
    public Voice findById(int voiceId) {
        return voiceMapper.findVoiceById(voiceId);
    }

    public Voice findReadableById(int voiceId, CurrentUser currentUser) {
        Voice voice = voiceMapper.findVoiceById(voiceId);
        if (voice == null) {
            return null;
        }
        if (!Boolean.TRUE.equals(voice.getPublicVisible()) && !canManage(voice, currentUser)) {
            throw forbidden();
        }
        return voice;
    }

    private void requireManage(Voice voice, CurrentUser currentUser) {
        if (voice != null && !canManage(voice, currentUser)) {
            throw forbidden();
        }
    }

    private boolean canManage(Voice voice, CurrentUser currentUser) {
        return currentUser.isAdmin()
                || voice.getOwnerUserId() != null && voice.getOwnerUserId().equals(currentUser.userId())
                || voice.getOwnerUserId() == null && currentUser.username().equals(voice.getOwnerUsername());
    }

    private AuthenticationException forbidden() {
        return new AuthenticationException(HttpStatus.FORBIDDEN, "FORBIDDEN", "无权操作该声音资源");
    }
}
