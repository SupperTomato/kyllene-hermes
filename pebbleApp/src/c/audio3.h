#pragma once

// Pebble audio (wear3): voice memos recorded to the watch's storage and moved to the phone when it's in reach,
// questions recorded here for the phone to write down when Pebble's dictation can't be had, and the reply's own voice
// on the speaker. Each needs SDK 4.44's microphone or speaker API and a watch with the hardware; built with an older
// SDK, or on a watch without them, these do nothing and say so (audio3_abilities() is 0).
//
// What the phone sends and takes is in shared/wearlink's Wear3PebbleAudio.kt.

#include <pebble.h>

#define AUDIO3_CAN_PLAY 1
#define AUDIO3_CAN_RECORD 2

// The phone's status flags for audio (Wear3PebbleAudio.FLAG_*).
#define AUDIO3_FLAG_SPEAKER 16
#define AUDIO3_FLAG_PHONE_SPEECH 32
#define AUDIO3_FLAG_PHONE_SPEECH_ONLY 64
#define AUDIO3_FLAG_MEMOS 128

// What this watch can do, for the status request.
int audio3_abilities(void);

void audio3_init(void);
void audio3_deinit(void);

// The phone's status flags, as each status comes.
void audio3_on_status(int flags);
// A message from the phone of an audio type (72 to 74).
void audio3_on_message(DictionaryIterator *in, int type);
// One of this side's messages went, or didn't.
void audio3_on_sent(int type);
void audio3_on_send_failed(int type);

// Memos: the phone takes them and this watch can record.
bool audio3_memos_available(void);
// Opens the recorder: Select stops and queues the memo for the phone, Back drops it.
void audio3_record_memo(void);

// Questions: always recorded here and written down on the phone.
bool audio3_questions_on_phone(void);
// Questions: recorded here when Pebble's dictation can't be had.
bool audio3_questions_fallback(void);
// Opens the recorder for question [ask_id] in chat [chat_id] ("" for a new one); false when it can't record.
// [dropped] hears when it ends without going to the phone (cancelled, or too short).
bool audio3_record_question(const char *ask_id, const char *chat_id, void (*dropped)(void));

// The reply's voice on the speaker: whether it's playing or paused, whether there's one to play again.
bool audio3_speaker_active(void);
bool audio3_speaker_paused(void);
bool audio3_speaker_has_audio(void);
void audio3_speaker_pause(void);
void audio3_speaker_resume(void);
void audio3_speaker_stop(void);
void audio3_speaker_replay(void);
// How far the reply's voice has come from the phone, 0..100, or -1 when the phone doesn't know its length yet.
int audio3_speaker_progress(void);
