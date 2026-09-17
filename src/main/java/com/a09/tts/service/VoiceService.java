package com.a09.tts.service;

import com.a09.tts.auth.CurrentUser;
import com.a09.tts.pojo.Voice;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface VoiceService {

    List<Voice> findVisibleVoiceByName(
            String voiceName, CurrentUser currentUser, int offset, int limit);

    List<Voice> findVisibleVoices(CurrentUser currentUser, int offset, int limit);

    int deleteVoiceById(int voiceId, CurrentUser currentUser);

    int updateVoiceSample(Voice voice, CurrentUser currentUser);

    Voice upload(String name, String scene, boolean publicVisible, CurrentUser currentUser, MultipartFile file)
            throws Exception;

    Voice findById(int voiceId);

    Voice findReadableById(int voiceId, CurrentUser currentUser);
}
