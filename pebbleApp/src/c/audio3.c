#include "audio3.h"
#include "theme.h"
#include "link.h"

// Pebble audio (wear3). Memos and recorded questions are 8 kHz IMA ADPCM (two samples a byte), kept in the watch's
// storage in 256-byte records until the phone says it has them, then moved over in pieces from where the phone says it
// got to, with their CRC-32, so a transfer cut off goes on later. The reply's voice comes as 8 kHz signed 8-bit audio,
// pulled from the phone a piece at a time as the speaker's buffer has room (after hermes-wristbound's speaker.c, MIT).

#if defined(_PBL_API_EXISTS_mic_capture_start)
#define AUDIO3_RECORD 1
#endif
#if defined(_PBL_API_EXISTS_speaker_stream_open)
#define AUDIO3_PLAY 1
#endif

enum {
  MEMO_BEGIN = 10, MEMO_DATA = 11, MEMO_END = 12, SPEAKER_PULL = 13,
  MEMO_ACK = 72, SPEAKER_READY = 73, SPEAKER_DATA = 74,
};
enum { ACK_CONTINUE = 0, ACK_STORED = 1, ACK_RESTART = 2 };

static int s_flags;

int audio3_abilities(void) {
  int abilities = 0;
#ifdef AUDIO3_RECORD
  abilities |= AUDIO3_CAN_RECORD;
#endif
#ifdef AUDIO3_PLAY
  abilities |= AUDIO3_CAN_PLAY;
#endif
  return abilities;
}

// The phone's audio flags, kept: memos can be recorded with the phone out of reach, as the phone last allowed.
#define KEY_AUDIO_FLAGS 299
#define AUDIO3_FLAGS (AUDIO3_FLAG_SPEAKER | AUDIO3_FLAG_PHONE_SPEECH | AUDIO3_FLAG_PHONE_SPEECH_ONLY | AUDIO3_FLAG_MEMOS)

void audio3_on_status(int flags) {
  const int audio = flags & AUDIO3_FLAGS;
  if (audio != (s_flags & AUDIO3_FLAGS)) persist_write_int(KEY_AUDIO_FLAGS, audio);
  s_flags = flags;
}

bool audio3_memos_available(void) {
  return (audio3_abilities() & AUDIO3_CAN_RECORD) && (s_flags & AUDIO3_FLAG_MEMOS);
}

bool audio3_questions_on_phone(void) {
  return (audio3_abilities() & AUDIO3_CAN_RECORD) && (s_flags & AUDIO3_FLAG_PHONE_SPEECH_ONLY);
}

bool audio3_questions_fallback(void) {
  return (audio3_abilities() & AUDIO3_CAN_RECORD) && (s_flags & (AUDIO3_FLAG_PHONE_SPEECH | AUDIO3_FLAG_PHONE_SPEECH_ONLY));
}

#ifdef AUDIO3_RECORD

// ---- CRC-32 (zlib's), as the phone checks it ------------------------------------------------------------------

static uint32_t prv_crc32(uint32_t crc, const uint8_t *data, size_t len) {
  crc = ~crc;
  for (size_t i = 0; i < len; i++) {
    crc ^= data[i];
    for (int k = 0; k < 8; k++) crc = (crc & 1) ? (crc >> 1) ^ 0xEDB88320u : crc >> 1;
  }
  return ~crc;
}

// ---- The memo store -------------------------------------------------------------------------------------------

#define KEY_MEMO_COUNT 300
#define KEY_MEMO 301              // + index
#define KEY_AUDIO 0x10000         // + slot * 0x1000 + block
#define BLOCK 256
#define MEMO_MAX 6
#define BYTES_PER_SECOND 4000     // 8 kHz, 4 bits a sample
#define MAX_SECONDS 120
#define MIN_BYTES 2000            // half a second
#define RESERVE (24 * 1024)       // left for the app's other settings
#define CHUNK (3 * BLOCK)         // memo audio per message: the 1 KB outbox holds it with its keys

typedef enum { MEMO_QUEUED = 1, MEMO_SENT = 2 } MemoStatus;

typedef struct {
  int32_t id;
  uint32_t bytes;
  uint32_t crc;
  uint32_t recorded;
  uint8_t slot;
  uint8_t status;
  uint8_t ask;
  char ask_id[24];
  char chat_id[64];
} Memo;

static Memo s_memos[MEMO_MAX];
static int s_count;

static uint32_t prv_audio_key(uint8_t slot, uint32_t block) { return KEY_AUDIO + slot * 0x1000u + block; }

static void prv_index_save(void) {
  persist_write_int(KEY_MEMO_COUNT, s_count);
  for (int i = 0; i < s_count; i++) persist_write_data(KEY_MEMO + i, &s_memos[i], sizeof(Memo));
}

static Memo *prv_find(int32_t id) {
  for (int i = 0; i < s_count; i++) if (s_memos[i].id == id) return &s_memos[i];
  return NULL;
}

static void prv_erase(uint8_t slot, uint32_t bytes) {
  const uint32_t blocks = (bytes + BLOCK - 1) / BLOCK;
  for (uint32_t b = 0; b <= blocks; b++) {
    const uint32_t key = prv_audio_key(slot, b);
    if (persist_exists(key)) persist_delete(key);
  }
}

static void prv_forget(Memo *memo) {
  prv_erase(memo->slot, memo->bytes);
  const int index = (int)(memo - s_memos);
  memmove(&s_memos[index], &s_memos[index + 1], (s_count - index - 1) * sizeof(Memo));
  s_count--;
  prv_index_save();
}

static bool prv_slot_busy(uint8_t slot) {
  for (int i = 0; i < s_count; i++) if (s_memos[i].slot == slot) return true;
  return false;
}

static uint32_t prv_free_seconds(void) {
  uint32_t used = 0;
  for (int i = 0; i < s_count; i++) used += s_memos[i].bytes;
#if defined(_PBL_API_EXISTS_persist_get_max_size)
  const uint32_t max = (uint32_t)persist_get_max_size();
#else
  const uint32_t max = 512 * 1024;
#endif
  if (s_count >= MEMO_MAX || max < RESERVE + used) return 0;
  const uint32_t seconds = (max - RESERVE - used) / BYTES_PER_SECOND;
  return seconds > MAX_SECONDS ? MAX_SECONDS : seconds;
}

// ---- Recording ------------------------------------------------------------------------------------------------

static const int8_t INDEX_STEP[8] = { -1, -1, -1, -1, 2, 4, 6, 8 };
static const int16_t STEPS[89] = {
  7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73,
  80, 88, 97, 107, 118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494,
  544, 598, 658, 724, 796, 876, 963, 1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499,
  2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894, 6484, 7132, 7845, 8630, 9493, 10442, 11487,
  12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767 };

static int32_t s_predicted;
static int s_step_index;

static uint8_t prv_encode(int16_t sample) {
  const int step = STEPS[s_step_index];
  int diff = sample - s_predicted;
  uint8_t code = 0;
  if (diff < 0) { code = 8; diff = -diff; }
  int delta = step >> 3;
  if (diff >= step) { code |= 4; diff -= step; delta += step; }
  if (diff >= (step >> 1)) { code |= 2; diff -= step >> 1; delta += step >> 1; }
  if (diff >= (step >> 2)) { code |= 1; delta += step >> 2; }
  s_predicted += (code & 8) ? -delta : delta;
  if (s_predicted > 32767) s_predicted = 32767;
  if (s_predicted < -32768) s_predicted = -32768;
  s_step_index += INDEX_STEP[code & 7];
  if (s_step_index < 0) s_step_index = 0;
  if (s_step_index > 88) s_step_index = 88;
  return code;
}

// The microphone is quiet: boosted before 4-bit coding, as the phone's own clean-up expects.
#define INPUT_GAIN 4

static bool s_recording;
static Memo s_new;
static uint8_t s_block[BLOCK];
static uint16_t s_block_len;
static uint32_t s_block_no;
static uint8_t s_nibble;
static bool s_have_nibble;
static int32_t s_pair;
static bool s_odd;
static uint32_t s_limit;

static void prv_flush_block(void) {
  if (!s_block_len) return;
  persist_write_data(prv_audio_key(s_new.slot, s_block_no), s_block, s_block_len);
  s_new.crc = prv_crc32(s_new.crc, s_block, s_block_len);
  s_new.bytes += s_block_len;
  s_block_no++;
  s_block_len = 0;
}

static void prv_captured(const int16_t *samples, size_t count, void *context) {
  if (!s_recording) return;
  for (size_t i = 0; i < count; i++) {
    // 16 kHz in, 8 kHz kept: each pair averaged (a light low-pass), then boosted.
    s_pair += samples[i];
    s_odd = !s_odd;
    if (s_odd) continue;
    int32_t y = s_pair / 2 * INPUT_GAIN;
    s_pair = 0;
    if (y > 32767) y = 32767;
    if (y < -32768) y = -32768;
    const uint8_t code = prv_encode((int16_t)y);
    if (!s_have_nibble) {
      s_nibble = code;
      s_have_nibble = true;
    } else {
      s_block[s_block_len++] = (uint8_t)(s_nibble | (code << 4));
      s_have_nibble = false;
      if (s_block_len == BLOCK) prv_flush_block();
    }
  }
  // Full: the recorder window notices and wraps up.
  if (s_new.bytes + s_block_len >= s_limit) s_recording = false;
}

static void prv_capture_stopped(MicCaptureStopReason reason, void *context) {
  s_recording = false;
}

static bool prv_record_start(bool ask, const char *ask_id, const char *chat_id) {
  if (s_recording) return false;
  const uint32_t seconds = prv_free_seconds();
  if (seconds < 5) return false;
  memset(&s_new, 0, sizeof(s_new));
  uint8_t slot = 0;
  while (slot < MEMO_MAX && prv_slot_busy(slot)) slot++;
  if (slot == MEMO_MAX) return false;
  s_new.slot = slot;
  s_new.id = (int32_t)(time(NULL) & 0x7FFFFFFF) ^ (int32_t)(rand() & 0xFFFF);
  s_new.recorded = (uint32_t)time(NULL);
  s_new.ask = ask ? 1 : 0;
  if (ask_id) strncpy(s_new.ask_id, ask_id, sizeof(s_new.ask_id) - 1);
  if (chat_id) strncpy(s_new.chat_id, chat_id, sizeof(s_new.chat_id) - 1);
  s_limit = seconds * BYTES_PER_SECOND;
  s_predicted = 0;
  s_step_index = 0;
  s_block_len = 0;
  s_block_no = 0;
  s_have_nibble = false;
  s_pair = 0;
  s_odd = false;
  prv_erase(slot, MAX_SECONDS * BYTES_PER_SECOND);
  if (mic_capture_start((MicCaptureHandlers){ .data = prv_captured, .stopped = prv_capture_stopped }, NULL) != MicCaptureStartOk) {
    return false;
  }
  s_recording = true;
  return true;
}

static void prv_pump(void);

// Stops the recording; [keep] queues it for the phone, else it's dropped. True when one was queued.
static bool prv_record_stop(bool keep) {
  mic_capture_stop();
  s_recording = false;
  prv_flush_block();
  if (s_new.id == 0) return false;
  if (!keep || s_new.bytes < MIN_BYTES || s_count >= MEMO_MAX) {
    prv_erase(s_new.slot, s_new.bytes);
    s_new.id = 0;
    return false;
  }
  s_new.status = MEMO_QUEUED;
  s_memos[s_count++] = s_new;
  prv_index_save();
  s_new.id = 0;
  prv_pump();
  return true;
}

// ---- The recorder window --------------------------------------------------------------------------------------

static Window *s_window;
static TextLayer *s_title_layer;
static TextLayer *s_time_layer;
static TextLayer *s_hint_layer;
static AppTimer *s_tick;
static bool s_question;
static char s_time_text[24];
static void (*s_dropped)(void);

static void prv_close_recorder(bool keep) {
  if (s_tick) app_timer_cancel(s_tick);
  s_tick = NULL;
  const bool queued = prv_record_stop(keep);
  if (s_question && !queued && s_dropped) s_dropped();
  if (keep) {
    if (queued) vibes_short_pulse();
    else vibes_double_pulse();
  }
  if (s_window) window_stack_remove(s_window, true);
}

static void prv_tick(void *data) {
  s_tick = NULL;
  if (!s_recording) {
    // Full, or the system took the microphone: kept as it is.
    prv_close_recorder(true);
    return;
  }
  const uint32_t seconds = (s_new.bytes + s_block_len) / BYTES_PER_SECOND;
  snprintf(s_time_text, sizeof(s_time_text), "%lu:%02lu", (unsigned long)(seconds / 60), (unsigned long)(seconds % 60));
  text_layer_set_text(s_time_layer, s_time_text);
  s_tick = app_timer_register(500, prv_tick, NULL);
}

static void prv_recorder_select(ClickRecognizerRef recognizer, void *context) { prv_close_recorder(true); }
static void prv_recorder_back(ClickRecognizerRef recognizer, void *context) { prv_close_recorder(false); }

static void prv_recorder_clicks(void *context) {
  window_single_click_subscribe(BUTTON_ID_SELECT, prv_recorder_select);
  window_single_click_subscribe(BUTTON_ID_BACK, prv_recorder_back);
}

static void prv_recorder_load(Window *window) {
  Layer *root = window_get_root_layer(window);
  const GRect bounds = layer_get_bounds(root);
  const int top = bounds.size.h / 2 - 50;
  window_set_background_color(window, THEME_SKY);
  s_title_layer = text_layer_create(GRect(0, top, bounds.size.w, 30));
  theme_text_layer(s_title_layer, THEME_TEXT);
  text_layer_set_text(s_title_layer, s_question ? "Ask Hermes" : "Voice memo");
  text_layer_set_font(s_title_layer, fonts_get_system_font(FONT_KEY_GOTHIC_24_BOLD));
  text_layer_set_text_alignment(s_title_layer, GTextAlignmentCenter);
  layer_add_child(root, text_layer_get_layer(s_title_layer));
  s_time_layer = text_layer_create(GRect(0, top + 30, bounds.size.w, 34));
  theme_text_layer(s_time_layer, THEME_GOLD);
  text_layer_set_text(s_time_layer, "0:00");
  text_layer_set_font(s_time_layer, fonts_get_system_font(FONT_KEY_GOTHIC_28));
  text_layer_set_text_alignment(s_time_layer, GTextAlignmentCenter);
  layer_add_child(root, text_layer_get_layer(s_time_layer));
  s_hint_layer = text_layer_create(GRect(8, top + 66, bounds.size.w - 16, 44));
  theme_text_layer(s_hint_layer, THEME_TEXT_2);
  text_layer_set_text(s_hint_layer, s_question ? "Select: send\nBack: cancel" : "Select: keep for the phone\nBack: drop");
  text_layer_set_font(s_hint_layer, fonts_get_system_font(FONT_KEY_GOTHIC_18));
  text_layer_set_text_alignment(s_hint_layer, GTextAlignmentCenter);
  layer_add_child(root, text_layer_get_layer(s_hint_layer));
}

static void prv_recorder_unload(Window *window) {
  // Gone some other way (the app closing): whatever was said is kept.
  if (s_recording) prv_record_stop(true);
  if (s_tick) app_timer_cancel(s_tick);
  s_tick = NULL;
  text_layer_destroy(s_title_layer);
  text_layer_destroy(s_time_layer);
  text_layer_destroy(s_hint_layer);
  window_destroy(s_window);
  s_window = NULL;
}

static bool prv_open_recorder(bool question, const char *ask_id, const char *chat_id) {
  if (s_window || !prv_record_start(question, ask_id, chat_id)) return false;
  s_question = question;
  s_window = window_create();
  window_set_click_config_provider(s_window, prv_recorder_clicks);
  window_set_window_handlers(s_window, (WindowHandlers){ .load = prv_recorder_load, .unload = prv_recorder_unload });
  window_stack_push(s_window, true);
  vibes_short_pulse();
  s_tick = app_timer_register(500, prv_tick, NULL);
  return true;
}

void audio3_record_memo(void) {
  if (!prv_open_recorder(false, NULL, NULL)) vibes_double_pulse();
}

bool audio3_record_question(const char *ask_id, const char *chat_id, void (*dropped)(void)) {
  s_dropped = dropped;
  return prv_open_recorder(true, ask_id, chat_id);
}

// ---- Moving memos to the phone --------------------------------------------------------------------------------

typedef enum { UP_IDLE, UP_BEGUN, UP_SENDING, UP_ENDED } UpState;

static UpState s_up;
static int32_t s_up_id;
static uint32_t s_up_offset;
static uint32_t s_up_pending;   // bytes in the message on its way
static bool s_up_busy;          // a message of ours is on its way
static time_t s_up_since;
static AppTimer *s_pump_timer;

static Memo *prv_next_queued(void) {
  Memo *oldest = NULL;
  for (int i = 0; i < s_count; i++) {
    if (s_memos[i].status == MEMO_QUEUED && (!oldest || s_memos[i].recorded < oldest->recorded)) oldest = &s_memos[i];
  }
  return oldest;
}

static void prv_pump_later(void *data) {
  s_pump_timer = NULL;
  prv_pump();
}

static void prv_pump(void) {
  // Something left to move: checked again now and then, as the phone comes and goes.
  if (!s_pump_timer && prv_next_queued()) s_pump_timer = app_timer_register(2000, prv_pump_later, NULL);
  if (s_up_busy || s_recording || !link_phone_connected()) return;
  // The phone stopped answering: start again from what it says it has.
  if ((s_up == UP_BEGUN || s_up == UP_ENDED) && time(NULL) - s_up_since > 12) s_up = UP_IDLE;
  if (s_up == UP_IDLE) {
    Memo *memo = prv_next_queued();
    if (!memo || !(s_flags & (memo->ask ? (AUDIO3_FLAG_PHONE_SPEECH | AUDIO3_FLAG_PHONE_SPEECH_ONLY) : AUDIO3_FLAG_MEMOS))) return;
    DictionaryIterator *out;
    if (app_message_outbox_begin(&out) != APP_MSG_OK) return;
    dict_write_int32(out, MESSAGE_KEY_TYPE, MEMO_BEGIN);
    dict_write_int32(out, MESSAGE_KEY_MEMO_ID, memo->id);
    dict_write_int32(out, MESSAGE_KEY_AUDIO_TOTAL, (int32_t)memo->bytes);
    dict_write_int32(out, MESSAGE_KEY_AUDIO_CRC, (int32_t)memo->crc);
    dict_write_int32(out, MESSAGE_KEY_RECORDED_AT, (int32_t)memo->recorded);
    dict_write_int32(out, MESSAGE_KEY_MEMO_FLAGS, memo->ask ? 1 : 0);
    if (memo->ask && memo->ask_id[0]) dict_write_cstring(out, MESSAGE_KEY_ASK_ID, memo->ask_id);
    if (memo->chat_id[0]) dict_write_cstring(out, MESSAGE_KEY_CHAT_ID, memo->chat_id);
    if (app_message_outbox_send() == APP_MSG_OK) {
      s_up_busy = true;
      s_up_id = memo->id;
      s_up_offset = 0;
      s_up = UP_BEGUN;
      s_up_since = time(NULL);
    }
    return;
  }
  if (s_up != UP_SENDING) return;
  Memo *memo = prv_find(s_up_id);
  if (!memo || memo->status != MEMO_QUEUED) {
    s_up = UP_IDLE;
    return;
  }
  DictionaryIterator *out;
  if (s_up_offset >= memo->bytes) {
    if (app_message_outbox_begin(&out) != APP_MSG_OK) return;
    dict_write_int32(out, MESSAGE_KEY_TYPE, MEMO_END);
    dict_write_int32(out, MESSAGE_KEY_MEMO_ID, memo->id);
    if (app_message_outbox_send() == APP_MSG_OK) {
      s_up_busy = true;
      s_up = UP_ENDED;
      s_up_since = time(NULL);
    }
    return;
  }
  // Whole records, as many as one message holds: offsets stay on record boundaries.
  static uint8_t chunk[CHUNK];
  uint16_t len = 0;
  uint32_t block = s_up_offset / BLOCK;
  while (len + BLOCK <= CHUNK && s_up_offset + len < memo->bytes) {
    const int got = persist_read_data(prv_audio_key(memo->slot, block++), chunk + len, BLOCK);
    if (got <= 0) break;
    len += (uint16_t)got;
  }
  if (len == 0) {
    // The audio is gone from storage: nothing left to send.
    prv_forget(memo);
    s_up = UP_IDLE;
    return;
  }
  if (app_message_outbox_begin(&out) != APP_MSG_OK) return;
  dict_write_int32(out, MESSAGE_KEY_TYPE, MEMO_DATA);
  dict_write_int32(out, MESSAGE_KEY_MEMO_ID, memo->id);
  dict_write_int32(out, MESSAGE_KEY_AUDIO_OFFSET, (int32_t)s_up_offset);
  dict_write_data(out, MESSAGE_KEY_AUDIO, chunk, len);
  if (app_message_outbox_send() == APP_MSG_OK) {
    s_up_busy = true;
    s_up_pending = len;
  }
}

static void prv_on_memo_ack(DictionaryIterator *in) {
  const Tuple *id = dict_find(in, MESSAGE_KEY_MEMO_ID);
  const Tuple *ack = dict_find(in, MESSAGE_KEY_INDEX);
  const Tuple *offset = dict_find(in, MESSAGE_KEY_AUDIO_OFFSET);
  if (!id || !ack || id->value->int32 != s_up_id) return;
  Memo *memo = prv_find(s_up_id);
  if (!memo) {
    s_up = UP_IDLE;
    return;
  }
  if (ack->value->int32 == ACK_STORED) {
    // Only now does the watch let go of its copy.
    prv_forget(memo);
    s_up = UP_IDLE;
  } else if (ack->value->int32 == ACK_RESTART) {
    s_up = UP_IDLE;
  } else {
    const uint32_t at = offset ? (uint32_t)offset->value->int32 : 0;
    s_up_offset = at - (at % BLOCK);
    s_up = UP_SENDING;
  }
  prv_pump();
}

static void prv_memo_sent(int type) {
  if (type == MEMO_BEGIN || type == MEMO_END) {
    s_up_busy = false;
  } else if (type == MEMO_DATA) {
    s_up_busy = false;
    s_up_offset += s_up_pending;
    s_up_pending = 0;
    prv_pump();
  }
}

static void prv_memo_failed(int type) {
  if (type == MEMO_BEGIN || type == MEMO_DATA || type == MEMO_END) {
    s_up_busy = false;
    s_up_pending = 0;
    // Tried again from where the phone says it got to.
    s_up = UP_IDLE;
  }
}

static void prv_memo_init(void) {
  s_count = persist_exists(KEY_MEMO_COUNT) ? persist_read_int(KEY_MEMO_COUNT) : 0;
  if (s_count < 0 || s_count > MEMO_MAX) s_count = 0;
  for (int i = 0; i < s_count; i++) {
    if (persist_read_data(KEY_MEMO + i, &s_memos[i], sizeof(Memo)) != (int)sizeof(Memo)) {
      s_count = i;
      break;
    }
  }
  prv_pump();
}

static void prv_memo_deinit(void) {
  if (s_recording) prv_record_stop(true);
  if (s_pump_timer) app_timer_cancel(s_pump_timer);
  s_pump_timer = NULL;
}

#else

// No microphone API in this SDK, or none on this watch: nothing is recorded, and nothing waits to be moved.
void audio3_record_memo(void) { vibes_double_pulse(); }
bool audio3_record_question(const char *ask_id, const char *chat_id, void (*dropped)(void)) { return false; }
static void prv_on_memo_ack(DictionaryIterator *in) {}
static void prv_memo_sent(int type) {}
static void prv_memo_failed(int type) {}
static void prv_memo_init(void) {}
static void prv_memo_deinit(void) {}

#endif

// ---- The reply's voice on the speaker -------------------------------------------------------------------------

#ifdef AUDIO3_PLAY
#if defined(PBL_PLATFORM_FLINT)
#define RING_SIZE (12 * 1024)
#else
#define RING_SIZE (24 * 1024)
#endif
#define PULL_BYTES 1024
#define FEED_MS 50
#define MAX_WRITE 4096
#define VOLUME 100

static uint8_t *s_ring;
static uint32_t s_head, s_tail, s_used;
static AppTimer *s_feed;
static bool s_open;
static bool s_paused;
static bool s_pulling;
static uint32_t s_offset;     // how much of the phone's audio has come
static int32_t s_total;       // its length, 0 while the phone doesn't know
static char s_speech_id[24];
static time_t s_pull_since;

static void prv_speaker_close(void) {
  if (s_feed) app_timer_cancel(s_feed);
  s_feed = NULL;
  if (s_open) speaker_stop();
  s_open = false;
  s_head = s_tail = s_used = 0;
}

static void prv_pull(void) {
  if (s_pulling && time(NULL) - s_pull_since < 5) return;
  if (!s_speech_id[0] || (s_total > 0 && s_offset >= (uint32_t)s_total)) return;
  if (RING_SIZE - s_used < PULL_BYTES) return;
  DictionaryIterator *out;
  if (app_message_outbox_begin(&out) != APP_MSG_OK) return;
  dict_write_int32(out, MESSAGE_KEY_TYPE, SPEAKER_PULL);
  dict_write_cstring(out, MESSAGE_KEY_ASK_ID, s_speech_id);
  dict_write_int32(out, MESSAGE_KEY_AUDIO_OFFSET, (int32_t)s_offset);
  if (app_message_outbox_send() == APP_MSG_OK) {
    s_pulling = true;
    s_pull_since = time(NULL);
  }
}

static void prv_feed(void *data) {
  s_feed = NULL;
  if (!s_open || s_paused) return;
  while (s_used > 0) {
    uint32_t run = s_used;
    if (s_tail + run > RING_SIZE) run = RING_SIZE - s_tail;
    if (run > MAX_WRITE) run = MAX_WRITE;
    const uint32_t wrote = speaker_stream_write(s_ring + s_tail, run);
    if (wrote == 0) break;
    s_tail = (s_tail + wrote) % RING_SIZE;
    s_used -= wrote;
  }
  if (s_total > 0 && s_offset >= (uint32_t)s_total && s_used == 0) {
    // All handed over: the speaker plays out what it has.
    speaker_stream_close();
    s_open = false;
    return;
  }
  prv_pull();
  s_feed = app_timer_register(FEED_MS, prv_feed, NULL);
}

static bool prv_speaker_open(void) {
  if (speaker_is_muted() || quiet_time_is_active()) return false;
  if (!s_ring) s_ring = malloc(RING_SIZE);
  if (!s_ring) return false;
  prv_speaker_close();
  if (!speaker_stream_open(SpeakerPcmFormat_8kHz_8bit, VOLUME)) return false;
  s_open = true;
  s_paused = false;
  s_feed = app_timer_register(FEED_MS, prv_feed, NULL);
  return true;
}

static void prv_on_speaker_ready(DictionaryIterator *in) {
  const Tuple *id = dict_find(in, MESSAGE_KEY_ASK_ID);
  const Tuple *total = dict_find(in, MESSAGE_KEY_AUDIO_TOTAL);
  if (!id || id->type != TUPLE_CSTRING || !(s_flags & AUDIO3_FLAG_SPEAKER)) return;
  strncpy(s_speech_id, id->value->cstring, sizeof(s_speech_id) - 1);
  s_speech_id[sizeof(s_speech_id) - 1] = 0;
  s_offset = 0;
  s_total = total ? total->value->int32 : 0;
  s_pulling = false;
  if (prv_speaker_open()) prv_pull();
}

static void prv_on_speaker_data(DictionaryIterator *in) {
  const Tuple *id = dict_find(in, MESSAGE_KEY_ASK_ID);
  const Tuple *offset = dict_find(in, MESSAGE_KEY_AUDIO_OFFSET);
  const Tuple *total = dict_find(in, MESSAGE_KEY_AUDIO_TOTAL);
  const Tuple *audio = dict_find(in, MESSAGE_KEY_AUDIO);
  s_pulling = false;
  if (!id || id->type != TUPLE_CSTRING || strcmp(id->value->cstring, s_speech_id) != 0) return;
  if (total && total->value->int32 > 0) s_total = total->value->int32;
  if (!offset || (uint32_t)offset->value->int32 != s_offset) return;
  const uint32_t len = audio ? audio->length : 0;
  if (!s_open || len == 0 || len > RING_SIZE - s_used) return;
  for (uint32_t i = 0; i < len; i++) {
    s_ring[s_head] = audio->value->data[i];
    s_head = (s_head + 1) % RING_SIZE;
  }
  s_used += len;
  s_offset += len;
}
#endif

bool audio3_speaker_active(void) {
#ifdef AUDIO3_PLAY
  return s_open || s_paused;
#else
  return false;
#endif
}

bool audio3_speaker_paused(void) {
#ifdef AUDIO3_PLAY
  return s_paused;
#else
  return false;
#endif
}

bool audio3_speaker_has_audio(void) {
#ifdef AUDIO3_PLAY
  return s_speech_id[0] != 0;
#else
  return false;
#endif
}

void audio3_speaker_pause(void) {
#ifdef AUDIO3_PLAY
  if (!s_open) return;
  // What's in the buffer stays; the speaker stops now and opens again on Resume.
  s_paused = true;
  if (s_feed) app_timer_cancel(s_feed);
  s_feed = NULL;
  speaker_stop();
  s_open = false;
#endif
}

void audio3_speaker_resume(void) {
#ifdef AUDIO3_PLAY
  if (!s_paused) return;
  s_paused = false;
  if (speaker_is_muted() || !speaker_stream_open(SpeakerPcmFormat_8kHz_8bit, VOLUME)) return;
  s_open = true;
  s_feed = app_timer_register(FEED_MS, prv_feed, NULL);
#endif
}

void audio3_speaker_stop(void) {
#ifdef AUDIO3_PLAY
  s_paused = false;
  prv_speaker_close();
  // The rest isn't asked for: the reply's voice stays on the phone for Replay.
  s_total = (int32_t)s_offset;
#endif
}

void audio3_speaker_replay(void) {
#ifdef AUDIO3_PLAY
  if (!s_speech_id[0]) return;
  s_offset = 0;
  s_total = 0;
  s_pulling = false;
  if (prv_speaker_open()) prv_pull();
#endif
}

int audio3_speaker_progress(void) {
#ifdef AUDIO3_PLAY
  if (s_total <= 0) return -1;
  return (int)(s_offset * 100 / (uint32_t)s_total);
#else
  return -1;
#endif
}

// ---- The link -------------------------------------------------------------------------------------------------

void audio3_on_message(DictionaryIterator *in, int type) {
  switch (type) {
    case MEMO_ACK: prv_on_memo_ack(in); break;
#ifdef AUDIO3_PLAY
    case SPEAKER_READY: prv_on_speaker_ready(in); break;
    case SPEAKER_DATA: prv_on_speaker_data(in); break;
#endif
    default: break;
  }
}

void audio3_on_sent(int type) {
  prv_memo_sent(type);
}

void audio3_on_send_failed(int type) {
  prv_memo_failed(type);
#ifdef AUDIO3_PLAY
  if (type == SPEAKER_PULL) s_pulling = false;
#endif
}

void audio3_init(void) {
  if (persist_exists(KEY_AUDIO_FLAGS)) s_flags = persist_read_int(KEY_AUDIO_FLAGS) & AUDIO3_FLAGS;
  prv_memo_init();
}

void audio3_deinit(void) {
  prv_memo_deinit();
#ifdef AUDIO3_PLAY
  prv_speaker_close();
  free(s_ring);
  s_ring = NULL;
#endif
}
