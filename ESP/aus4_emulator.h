#pragma once
#include <Arduino.h>
#include <SPI.h>
#include <mcp2515.h>
#include <WiFi.h>

// ============================================================================
// AUS4 / Infotainment ECU Emulator (SA = 0x4C) for Scania NTG (500 kbps)
// Version 10.0
// ============================================================================

// --- Состояние эмулятора ГУ ---
static uint8_t  aus4SourceCode      = 0x20; // 0x20=SD/USB, 0x01=FM, 0x08=AM, 0x30=BT, 0x50=AUX
static uint8_t  aus4Volume32        = 12;   // Громкость 0..32
static bool     aus4Muted           = false;
static uint8_t  aus4PlayMode        = 0xE4; // 0xE4=Play, 0xC4=Changed/Pause
static uint8_t  aus4TrackNumber     = 1;
static uint16_t aus4TrackTimeSec    = 0;

static char aus4Title[64]           = "Player";
static char aus4Artist[64]          = "Media";
static char aus4Album[64]           = " ";
static char aus4ShortStatus[16]     = "SD-CARD1";
static char aus4FreqStr[16]         = "FM 100.0";

static bool aus4PhoneActive         = false;
static char aus4PhoneText[48]       = "";

static char aus4Vin[18]             = "YS2R6X20005602831";
static bool aus4VinCaptured         = false;
static uint8_t aus4VinExpectedPkts  = 0;
static uint8_t aus4VinRaw[24]       = {0};

static volatile bool aus4ForceBamRefresh = false;
static unsigned long aus4LastUsbTxtMs    = 0;
static unsigned long aus4LastRaiseTxtMs  = 0;
static bool aus4HasValidMediaText        = false;

// --- Буфер многокадровой передачи J1939 BAM ---
struct Aus4BamState {
  bool active = false;
  uint8_t buf[70];
  uint8_t packets = 0;
  uint8_t curPkt = 1;
  unsigned long nextTxMs = 0;
  unsigned long startMs = 0;
} static aus4Bam;

// --- Буфер UDS ISO-TP (увеличен до 128 байт под длинные DID 0xFD0D = 75 байт) ---
struct Aus4UdsTxState {
  bool active = false;
  bool waitingFc = false;
  uint8_t buf[128];
  uint16_t len = 0;
  uint16_t offset = 0;
  uint8_t seq = 1;
  uint8_t blockSize = 0;
  uint8_t blockCount = 0;
  uint8_t sepTimeMs = 10;
  unsigned long startMs = 0;
  unsigned long lastTxMs = 0;
  uint32_t respId = 0x1CDAFA4C;
} static aus4UdsTx;

// --- Вспомогательные функции управления медиа-данными ---
inline void aus4NotifyMediaChanged() {
  aus4ForceBamRefresh = true;
}

inline void aus4SetDefaultPlaceholder() {
  if (strcmp(aus4Title, "Player") != 0 || strcmp(aus4Artist, "Media") != 0) {
    strcpy(aus4Artist, "Media");
    strcpy(aus4Title, "Player");
    strcpy(aus4Album, " ");
    aus4HasValidMediaText = false;
    aus4NotifyMediaChanged();
  }
}

// Трехуровневый приоритет текста: TXT (USB) -> Raise -> Заглушка "Media - Player"
inline void aus4UpdateTrackMeta(const char* rawText, bool fromUsbTxt) {
  unsigned long now = millis();

  if (!rawText || rawText[0] == '\0') {
    if (fromUsbTxt) aus4LastUsbTxtMs = 0;
    return;
  }

  // Игнорируем пробелы-заглушки от Android
  bool onlySpaces = true;
  for (size_t i = 0; rawText[i] != '\0'; i++) {
    if (rawText[i] != ' ' && rawText[i] != '\t' && rawText[i] != '\r' && rawText[i] != '\n') {
      onlySpaces = false;
      break;
    }
  }
  if (onlySpaces) return;

  // Если пришел Raise, но TXT от USB активен (< 12 сек назад) — не перетираем
  if (!fromUsbTxt && aus4LastUsbTxtMs > 0 && (now - aus4LastUsbTxtMs < 12000UL)) {
    return;
  }

  if (fromUsbTxt) aus4LastUsbTxtMs = now;
  else aus4LastRaiseTxtMs = now;

  char clean[64];
  strncpy(clean, rawText, sizeof(clean) - 1);
  clean[sizeof(clean) - 1] = '\0';
  size_t clen = strlen(clean);
  if (clen > 0 && ((uint8_t)clean[clen - 1] & 0xC0) == 0xC0) {
    clean[clen - 1] = '\0';
  }

  char newArtist[64] = " ";
  char newTitle[64]  = "";

  // Разделяем "Исполнитель - Композиция"
  char* sep = strstr(clean, " - ");
  if (sep != nullptr) {
    size_t aLen = (size_t)(sep - clean);
    if (aLen >= sizeof(newArtist)) aLen = sizeof(newArtist) - 1;
    memcpy(newArtist, clean, aLen);
    newArtist[aLen] = '\0';

    const char* tPtr = sep + 3;
    strncpy(newTitle, tPtr, sizeof(newTitle) - 1);
    newTitle[sizeof(newTitle) - 1] = '\0';
  } else {
    strncpy(newTitle, clean, sizeof(newTitle) - 1);
    newTitle[sizeof(newTitle) - 1] = '\0';
    strcpy(newArtist, " ");
  }

  aus4HasValidMediaText = true;
  bool changed = (strcmp(aus4Title, newTitle) != 0) || (strcmp(aus4Artist, newArtist) != 0);
  if (changed) {
    strcpy(aus4Title, newTitle);
    strcpy(aus4Artist, newArtist);
    strcpy(aus4Album, " ");
    aus4TrackTimeSec = 0;
    aus4TrackNumber++;
    if (aus4TrackNumber == 0 || aus4TrackNumber > 99) aus4TrackNumber = 1;
    aus4NotifyMediaChanged();
  }
}

// --- Защищенная отправка CAN с ожиданием свободного TX-буфера MCP2515 (500 кбит/с) ---
inline bool aus4SendCan(MCP2515* mcp, uint32_t id, const uint8_t* d, uint8_t dlc = 8) {
  if (!mcp) return false;
  struct can_frame f;
  f.can_id = id | CAN_EFF_FLAG;
  f.can_dlc = dlc;
  memset(f.data, 0xFF, 8);
  memcpy(f.data, d, dlc);

  uint32_t startUs = micros();
  while (micros() - startUs < 1500) {
    if (mcp->sendMessage(&f) == MCP2515::ERROR_OK) {
      return true;
    }
    delayMicroseconds(50);
  }
  return false;
}

inline void aus4SetVolumeFromRaise(uint8_t rawVol, uint8_t maxRaiseVol = 30, bool muted = false) {
  if (rawVol > maxRaiseVol) maxRaiseVol = 40;
  aus4Volume32 = (uint8_t)constrain((int)round((float)rawVol * 32.0f / (float)maxRaiseVol), 0, 32);
  aus4Muted = muted || (aus4Volume32 == 0);
}

// --- Управление питанием Wi-Fi точки доступа (строго по ACC) ---
inline void aus4ManagePower(unsigned long now, bool accActive, const char* ssid, const char* pass) {
  static bool apStarted = false;
  if (accActive && !apStarted) {
    WiFi.mode(WIFI_AP);
    WiFi.softAP(ssid, pass);
    apStarted = true;
  } else if (!accActive && apStarted) {
    WiFi.softAPdisconnect(true);
    WiFi.mode(WIFI_OFF);
    apStarted = false;
  }
}
// --- Захват VIN из координатора (SA = 0x27) ---
inline void aus4CaptureVinFrame(const struct can_frame& f) {
  uint32_t id = f.can_id & CAN_EFF_MASK;
  if (id == 0x18ECFF27 && f.can_dlc >= 8 && f.data[0] == 0x20 && f.data[5] == 0xEC && f.data[6] == 0xFE) {
    aus4VinExpectedPkts = f.data[3];
    memset(aus4VinRaw, 0, sizeof(aus4VinRaw));
  } else if (id == 0x18EBFF27 && aus4VinExpectedPkts > 0 && f.can_dlc >= 8) {
    uint8_t seq = f.data[0];
    if (seq >= 1 && seq <= 3) {
      memcpy(&aus4VinRaw[(seq - 1) * 7], &f.data[1], 7);
      if (seq == aus4VinExpectedPkts) {
        char tmp[18];
        uint8_t idx = 0;
        for (uint8_t i = 0; i < 21 && idx < 17; i++) {
          char c = (char)aus4VinRaw[i];
          if (c == '*' || c == 0) break;
          if (c >= 0x20 && c <= 0x7E) tmp[idx++] = c;
        }
        if (idx == 17) {
          tmp[17] = '\0';
          memcpy(aus4Vin, tmp, 18);
          aus4VinCaptured = true;
        }
        aus4VinExpectedPkts = 0;
      }
    }
  }
}

// --- Синхронизация и ответы приборке (SA = 0x17) / координатору (SA = 0x27) ---
inline void aus4HandleClusterSync(MCP2515* mcp, const struct can_frame& f) {
  if (!mcp) return;
  uint32_t id = f.can_id & CAN_EFF_MASK;
  uint8_t pf = (id >> 16) & 0xFF;
  uint8_t da = (id >> 8) & 0xFF;
  uint8_t sa = id & 0xFF;

  // Пинг от приборки (0x17) или координатора (0x27) в адрес магнитолы (0x4C)
  if (pf == 0xEC && da == 0x4C) {
    const uint8_t hb[8] = {0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF};
    uint32_t respId = 0x18EC004C | (uint32_t(sa) << 8);
    aus4SendCan(mcp, respId, hb, 8);
    aus4NotifyMediaChanged();
    return;
  }

  // J1939 Request PGN (PF = 0xEA)
  if (pf == 0xEA && (da == 0x4C || da == 0xFF) && f.can_dlc >= 3) {
    uint32_t reqPgn = uint32_t(f.data[0]) | (uint32_t(f.data[1]) << 8) | (uint32_t(f.data[2]) << 16);
    if (reqPgn == 0x00EE00) {
      const uint8_t name[8] = {0x00, 0x00, 0x60, 0x05, 0x00, 0x82, 0x00, 0x80};
      aus4SendCan(mcp, 0x18EEFF4C, name, 8);
    } else if (da == 0x4C) {
      const uint8_t hb[8] = {0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF};
      aus4SendCan(mcp, 0x18EC174C, hb, 8);
    }
  }
}

// --- Многокадровая передача текста BAM (J1939 TP.CM_BAM + TP.DT) ---
inline void aus4StartBam(MCP2515* mcp, uint32_t ecId, uint32_t ebId,
                         uint8_t tag, uint8_t flag,
                         uint8_t m1, uint8_t m2, uint8_t m3,
                         const char* text) {
  if (aus4Bam.active || !mcp) return;
  const char* txt = (text && text[0]) ? text : " ";
  uint8_t slen = strnlen(txt, 54);
  memset(aus4Bam.buf, 0xFF, sizeof(aus4Bam.buf));
  aus4Bam.buf[0] = tag;
  aus4Bam.buf[1] = flag;
  aus4Bam.buf[2] = m1;
  aus4Bam.buf[3] = m2;
  aus4Bam.buf[4] = m3;
  memcpy(&aus4Bam.buf[5], txt, slen);

  uint16_t totalBytes = 5 + slen;
  aus4Bam.packets = (totalBytes + 6) / 7;
  aus4Bam.curPkt = 1;
  aus4Bam.active = true;
  aus4Bam.startMs = millis();
  aus4Bam.nextTxMs = millis() + 20;

  uint8_t bam[8] = {
    0x20,
    (uint8_t)(totalBytes & 0xFF),
    (uint8_t)((totalBytes >> 8) & 0xFF),
    aus4Bam.packets,
    0xFF,
    0x0E, 0xFF, 0x01
  };
  aus4SendCan(mcp, ecId, bam, 8);
}

inline void aus4ServiceBam(MCP2515* mcp) {
  if (!aus4Bam.active || !mcp) return;
  unsigned long now = millis();
  if (now - aus4Bam.startMs > 250UL) {
    aus4Bam.active = false;
    return;
  }

  if ((long)(now - aus4Bam.nextTxMs) < 0) return;

  uint8_t dt[8];
  dt[0] = aus4Bam.curPkt;
  memcpy(&dt[1], &aus4Bam.buf[(aus4Bam.curPkt - 1) * 7], 7);
  aus4SendCan(mcp, 0x18EBFF4C, dt, 8);

  aus4Bam.curPkt++;
  if (aus4Bam.curPkt > aus4Bam.packets) {
    aus4Bam.active = false;
  } else {
    aus4Bam.nextTxMs = now + 20;
  }
}

// --- UDS ISO-TP транспорт для диагностики SDP3 (0x1CDA4CFA <-> 0x1CDAFA4C) ---


inline void aus4SendUdsSingleTo(MCP2515* mcp, uint32_t respId, const uint8_t* payload, uint8_t len) {
  uint8_t d[8] = { len, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF };
  for (uint8_t i = 0; i < len && i < 7; i++) d[i + 1] = payload[i];
  aus4SendCan(mcp, respId, d, 8);
}

inline void aus4StartUdsMultiTo(MCP2515* mcp, uint32_t respId, const uint8_t* payload, uint16_t len) {
  if (len <= 7) {
    aus4SendUdsSingleTo(mcp, respId, payload, (uint8_t)len);
    return;
  }
  if (len > sizeof(aus4UdsTx.buf)) len = sizeof(aus4UdsTx.buf);
  memcpy(aus4UdsTx.buf, payload, len);
  aus4UdsTx.respId = respId;
  aus4UdsTx.len = len;
  aus4UdsTx.offset = 6;
  aus4UdsTx.seq = 1;
  aus4UdsTx.active = true;
  aus4UdsTx.waitingFc = true;
  aus4UdsTx.startMs = millis();

  uint8_t ff[8];
  ff[0] = 0x10 | ((len >> 8) & 0x0F);
  ff[1] = len & 0xFF;
  for (uint8_t i = 0; i < 6; i++) ff[i + 2] = payload[i];
  aus4SendCan(mcp, respId, ff, 8);
}

inline void aus4ServiceUdsIsoTp(MCP2515* mcp) {
  if (!aus4UdsTx.active) return;
  unsigned long now = millis();
  if (now - aus4UdsTx.startMs > 2000) { aus4UdsTx.active = false; return; }
  if (aus4UdsTx.waitingFc || (now - aus4UdsTx.lastTxMs < aus4UdsTx.sepTimeMs)) return;

  uint8_t cf[8] = { uint8_t(0x20 | (aus4UdsTx.seq & 0x0F)), 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF };
  uint16_t rem = aus4UdsTx.len - aus4UdsTx.offset;
  uint8_t chunk = (rem > 7) ? 7 : (uint8_t)rem;
  for (uint8_t i = 0; i < chunk; i++) cf[i + 1] = aus4UdsTx.buf[aus4UdsTx.offset + i];

  aus4SendCan(mcp, aus4UdsTx.respId, cf, 8);
  aus4UdsTx.offset += chunk;
  aus4UdsTx.seq = (aus4UdsTx.seq + 1) & 0x0F;
  aus4UdsTx.lastTxMs = now;
  aus4UdsTx.blockCount++;

  if (aus4UdsTx.offset >= aus4UdsTx.len) aus4UdsTx.active = false;
  else if (aus4UdsTx.blockSize > 0 && aus4UdsTx.blockCount >= aus4UdsTx.blockSize) aus4UdsTx.waitingFc = true;
}

inline void aus4SendDidAsciiTo(MCP2515* mcp, uint32_t respId, uint16_t did, const char* str) {
  uint8_t slen = strlen(str);
  uint8_t buf[64];
  if (slen > 58) slen = 58;
  buf[0] = 0x62;
  buf[1] = (did >> 8) & 0xFF;
  buf[2] = did & 0xFF;
  memcpy(&buf[3], str, slen);
  aus4StartUdsMultiTo(mcp, respId, buf, 3 + slen);
}

inline void aus4SendDidRawTo(MCP2515* mcp, uint32_t respId, uint16_t did, const uint8_t* raw, uint16_t rawLen) {
  uint8_t buf[128];
  if (rawLen > 120) rawLen = 120;
  buf[0] = 0x62;
  buf[1] = (did >> 8) & 0xFF;
  buf[2] = did & 0xFF;
  memcpy(&buf[3], raw, rawLen);
  aus4StartUdsMultiTo(mcp, respId, buf, 3 + rawLen);
}

// --- Полный обработчик UDS-диагностики SDP3 (все DID и сервисы из дампа) ---
// --- Универсальный обработчик UDS-диагностики (SDP3 0x1CDA4CFA и приборка 0x18DA4C2B) ---
inline void aus4HandleUdsFrame(MCP2515* mcp, const struct can_frame& f) {
  uint32_t id = f.can_id & CAN_EFF_MASK;
  uint8_t prio = (id >> 24) & 0xFF;
  uint8_t pf   = (id >> 16) & 0xFF;
  uint8_t da   = (id >> 8) & 0xFF;
  uint8_t sa   = id & 0xFF;

  bool isPhysToMe = (pf == 0xDA && da == 0x4C);
  bool isFuncAll  = (pf == 0xDB && da == 0xFF);
  if (!isPhysToMe && !isFuncAll) return;

  // Зеркальный ID ответа (1CDA4CFA -> 1CDAFA4C, 18DA4C2B -> 18DA2B4C)
  uint32_t respId = (uint32_t(prio) << 24) | 0x00DA004C | (uint32_t(sa) << 8);
  uint8_t pci = f.data[0];

  // Flow Control (FC) от тестера или приборки
  if ((pci & 0xF0) == 0x30 && isPhysToMe) {
    if (aus4UdsTx.active) {
      aus4UdsTx.blockSize = f.data[1];
      aus4UdsTx.sepTimeMs = constrain(f.data[2], (uint8_t)5, (uint8_t)10);
      aus4UdsTx.blockCount = 0;
      aus4UdsTx.waitingFc = false;
      aus4UdsTx.lastTxMs = 0;
    }
    return;
  }

  uint8_t len = pci & 0x0F;
  if (len == 0 || len > 7) return;
  uint8_t sid = f.data[1];

  // 0x3E: TesterPresent
  if (sid == 0x3E) {
    if ((f.data[2] & 0x80) == 0 && isPhysToMe) {
      const uint8_t r[2] = { 0x7E, 0x00 };
      aus4SendUdsSingleTo(mcp, respId, r, 2);
    }
    return;
  }

  // 0x10: DiagnosticSessionControl
  if (sid == 0x10) {
    uint8_t sub = f.data[2] & 0x7F;
    if ((f.data[2] & 0x80) == 0) {
      const uint8_t r[6] = { 0x50, sub, 0x00, 0x64, 0x01, 0x90 };
      aus4SendUdsSingleTo(mcp, respId, r, 6);
    }
    return;
  }

  // 0x11: ECUReset
  if (sid == 0x11 && isPhysToMe) {
    const uint8_t r[2] = { 0x51, f.data[2] };
    aus4SendUdsSingleTo(mcp, respId, r, 2);
    return;
  }

  // 0x14: ClearDiagnosticInformation (сброс DTC без ошибок)
  if (sid == 0x14 && isPhysToMe) {
    const uint8_t r[1] = { 0x54 };
    aus4SendUdsSingleTo(mcp, respId, r, 1);
    return;
  }

  // 0x19: ReadDTCInformation (отдаем 0 активных/сохраненных неисправностей)
  if (sid == 0x19 && isPhysToMe) {
    uint8_t sub = f.data[2];
    if (sub == 0x02) {
      const uint8_t r[3] = { 0x59, 0x02, 0x09 }; // 0 DTC
      aus4SendUdsSingleTo(mcp, respId, r, 3);
    } else if (sub == 0x06 && len >= 6) {
      const uint8_t r[6] = { 0x59, 0x06, f.data[3], f.data[4], f.data[5], 0x00 };
      aus4SendUdsSingleTo(mcp, respId, r, 6);
    } else {
      const uint8_t r[3] = { 0x59, sub, 0x09 };
      aus4SendUdsSingleTo(mcp, respId, r, 3);
    }
    return;
  }

  // 0x22: ReadDataByIdentifier (все DID из дампа SDP3 и приборки)
  if (sid == 0x22 && isPhysToMe && len >= 3) {
    uint16_t did = (uint16_t(f.data[2]) << 8) | f.data[3];
    switch (did) {
      case 0xF186: { const uint8_t r[4] = { 0x62, 0xF1, 0x86, 0x01 }; aus4SendUdsSingleTo(mcp, respId, r, 4); break; }
      case 0xF187: aus4SendDidAsciiTo(mcp, respId, did, "2819280"); break;
      case 0xF188: aus4SendDidAsciiTo(mcp, respId, did, "2819335"); break;
      case 0xF18A: aus4SendDidAsciiTo(mcp, respId, did, "HARMAN INTERNATIONAL"); break;
      case 0xF18B: aus4SendDidAsciiTo(mcp, respId, did, "201006"); break;
      case 0xF18C: aus4SendDidAsciiTo(mcp, respId, did, "L2621935"); break;
      case 0xF190: aus4SendDidAsciiTo(mcp, respId, did, aus4Vin); break;
      case 0xF191: aus4SendDidAsciiTo(mcp, respId, did, "2595408"); break;
      case 0xF192: aus4SendDidAsciiTo(mcp, respId, did, "A557"); break;
      case 0xF193: aus4SendDidAsciiTo(mcp, respId, did, "C4"); break;
      case 0xF194: aus4SendDidAsciiTo(mcp, respId, did, "R62.5.0       "); break;
      case 0xF195: aus4SendDidAsciiTo(mcp, respId, did, "2019.CW25.4A "); break;
      case 0xF197: aus4SendDidAsciiTo(mcp, respId, did, "CUI AUS4"); break;
      case 0xF198: {
        const uint8_t d[10] = { 0x00, 0x00, 0x15, 0x86, 0x03, 0x00, 0x03, 0x20, 0x20, 0x20 };
        aus4SendDidRawTo(mcp, respId, did, d, sizeof(d)); break;
      }
      case 0xF199: aus4SendDidAsciiTo(mcp, respId, did, "261230"); break;
      case 0xF1B0: { const uint8_t r[5] = { 0x62, 0xF1, 0xB0, 0x00, 0x08 }; aus4SendUdsSingleTo(mcp, respId, r, 5); break; }
      case 0xF1B1: aus4SendDidAsciiTo(mcp, respId, did, "2285757"); break;
      case 0xF200: aus4SendDidAsciiTo(mcp, respId, did, "      "); break;
      case 0xF201: { const uint8_t r[7] = { 0x62, 0xF2, 0x01, 0xFF, 0xFF, 0xFF, 0xFF }; aus4SendUdsSingleTo(mcp, respId, r, 7); break; }
      case 0xF170: case 0xF19A: {
        const uint8_t d[10] = { 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF };
        aus4SendDidRawTo(mcp, respId, did, d, sizeof(d)); break;
      }
      case 0xF171: case 0xF19B: {
        const uint8_t d[6] = { 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF };
        aus4SendDidRawTo(mcp, respId, did, d, sizeof(d)); break;
      }
      case 0xFD00: { const uint8_t r[7] = { 0x62, 0xFD, 0x00, 0x00, 0x00, 0x01, 0xA2 }; aus4SendUdsSingleTo(mcp, respId, r, 7); break; }
      case 0xFD02: {
        const uint8_t d[20] = {
          0x00, 0x09, 0x18, 0x1A, 0x01, 0xD7, 0x0B, 0x9E, 0x00, 0x00,
          0x00, 0x00, 0x00, 0x08, 0xB2, 0xB2, 0x02, 0x20, 0xD9, 0xF8
        };
        aus4SendDidRawTo(mcp, respId, did, d, sizeof(d)); break;
      }
      case 0xFD03: {
        const uint8_t d[36] = {
          0x00, 0x00, 0x30, 0x22, 0x00, 0x1C, 0x3E, 0x86, 0x00, 0x00, 0x00, 0x00,
          0x00, 0x1C, 0x33, 0x70, 0x00, 0x4B, 0xF6, 0x85, 0x00, 0x00, 0x00, 0x00,
          0x01, 0x16, 0x28, 0x97, 0x00, 0x00, 0x00, 0x00, 0x00, 0x8D, 0x86, 0xBD
        };
        aus4SendDidRawTo(mcp, respId, did, d, sizeof(d)); break;
      }
      case 0xFD09: { const uint8_t r[7] = { 0x62, 0xFD, 0x09, 0x00, 0x07, 0x17, 0xE9 }; aus4SendUdsSingleTo(mcp, respId, r, 7); break; }
      case 0xFD0D: {
        const uint8_t d[72] = {
          0x00, 0x00, 0x05, 0x3A, 0x00, 0x00, 0x05, 0xF3, 0x00, 0x00, 0x00, 0x48,
          0x00, 0x00, 0x75, 0xD6, 0x00, 0x00, 0x68, 0x85, 0x00, 0x00, 0x0C, 0x4A,
          0x00, 0x00, 0x00, 0x1A, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x14, 0x00,
          0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x40, 0x57, 0x00, 0x00,
          0x0D, 0x53, 0x00, 0x00, 0x01, 0x27, 0x00, 0x00, 0x01, 0x2B, 0x00, 0x00,
          0x00, 0x24, 0x00, 0x00, 0x02, 0x59, 0x00, 0x00, 0x00, 0x4D, 0x00, 0x00
        };
        aus4SendDidRawTo(mcp, respId, did, d, sizeof(d)); break;
      }
      case 0xFD12: {
        const uint8_t d[40] = {
          0x00, 0x00, 0x00, 0x0A, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
          0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
          0x00, 0x00, 0x00, 0x44, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
          0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x01, 0x55
        };
        aus4SendDidRawTo(mcp, respId, did, d, sizeof(d)); break;
      }
      case 0xFD13: {
        const uint8_t d[56] = {
          0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
          0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x26, 0x00, 0x00, 0x01, 0x7D,
          0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
          0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00
        };
        aus4SendDidRawTo(mcp, respId, did, d, sizeof(d)); break;
      }
      case 0xFD14: {
        const uint8_t d[56] = {
          0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
          0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x01, 0x03,
          0x00, 0x00, 0x00, 0xA0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
          0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00
        };
        aus4SendDidRawTo(mcp, respId, did, d, sizeof(d)); break;
      }
      case 0xFD15: {
        const uint8_t d[56] = {
          0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
          0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0xD5,
          0x00, 0x00, 0x00, 0xCE, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
          0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00
        };
        aus4SendDidRawTo(mcp, respId, did, d, sizeof(d)); break;
      }
      case 0xFD16: {
        const uint8_t d[12] = { 0x00, 0x00, 0x01, 0xA4, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00 };
        aus4SendDidRawTo(mcp, respId, did, d, sizeof(d)); break;
      }
      default: {
        const uint8_t nrc[3] = { 0x7F, 0x22, 0x31 };
        aus4SendUdsSingleTo(mcp, respId, nrc, 3);
        break;
      }
    }
    return;
  }

  if (isPhysToMe) {
    const uint8_t nrc[3] = { 0x7F, sid, 0x11 };
    aus4SendUdsSingleTo(mcp, respId, nrc, 3);
  }
}


// --- Главный циклический планировщик эмулятора ГУ (SA = 0x4C) ---
inline void aus4ProcessPeriodic(MCP2515* mcp, bool accActive, bool nightMode) {
  static unsigned long last100ms = 0, last500ms = 0, last1000ms = 0, last5000ms = 0;
  static uint8_t bamPhase = 0;
  static bool wasAcc = false;
  static bool sendChangedFlag = false;
  unsigned long now = millis();

  aus4ServiceUdsIsoTp(mcp);
  if (aus4UdsTx.active) return;
  aus4ServiceBam(mcp);

  if (!accActive) {
    aus4Bam.active = false;
    if (wasAcc) {
      wasAcc = false;
      const uint8_t ff[8] = {0xFF,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF};
      const uint8_t sp[8] = {0x20,0x20,0x20,0x20,0x20,0x20,0x20,0x20};
      aus4SendCan(mcp, 0x19FF004C, ff, 8); aus4SendCan(mcp, 0x19FF014C, ff, 8);
      aus4SendCan(mcp, 0x19FF024C, ff, 8); aus4SendCan(mcp, 0x19FF034C, ff, 8);
      aus4SendCan(mcp, 0x19FF044C, ff, 8); aus4SendCan(mcp, 0x19FF054C, ff, 8);
      aus4SendCan(mcp, 0x19FF074C, ff, 8); aus4SendCan(mcp, 0x19FF094C, ff, 8);
      aus4SendCan(mcp, 0x19FF0B4C, ff, 8); aus4SendCan(mcp, 0x19FF0D4C, ff, 8);
      aus4SendCan(mcp, 0x18FFD14C, sp, 8);
      const uint8_t d[5] = {0xFF,0xFC,0xFF,0xFF,0xFF};
      aus4SendCan(mcp, 0x19FF0E4C, d, 5);
    }
    return;
  }

  if (!wasAcc) {
    wasAcc = true;
    const uint8_t name[8] = {0x00, 0x00, 0x60, 0x05, 0x00, 0x82, 0x00, 0x80};
    aus4SendCan(mcp, 0x18EEFF4C, name, 8);
    const uint8_t hb[8] = {0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF};
    aus4SendCan(mcp, 0x18EC174C, hb, 8);
    aus4ForceBamRefresh = true;
  }

  // Если ни TXT, ни Raise давно не обновляли текст — ставим заглушку "Media - Player"
  if (aus4HasValidMediaText &&
      (aus4LastUsbTxtMs == 0 || now - aus4LastUsbTxtMs > 30000UL) &&
      (aus4LastRaiseTxtMs == 0 || now - aus4LastRaiseTxtMs > 30000UL)) {
    aus4SetDefaultPlaceholder();
  }

  if (aus4ForceBamRefresh) {
    aus4ForceBamRefresh = false;
    aus4Bam.active = false;
    bamPhase = 0;
sendChangedFlag = true;
last500ms = now - 500;
}
bool isSd    = (aus4SourceCode == 0x20);
bool isFm    = (aus4SourceCode == 0x01);
bool isAm    = (aus4SourceCode == 0x08 || aus4SourceCode == 0x09 || aus4SourceCode == 0x0A);
bool isBt    = (aus4SourceCode == 0x30);
bool isAux   = (aus4SourceCode == 0x50);
bool isRadio = isFm || isAm;
bool active  = isSd || isRadio || isBt || isAux;
// 1. Цикл 100 мс: Heartbeat и статус воспроизведения
if (now - last100ms >= 100) {
last100ms = now;
const uint8_t f07[8] = {0xFF,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF};
const uint8_t f0d[8] = {0x41,0x55,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF};
aus4SendCan(mcp, 0x19FF074C, f07, 8);
aus4SendCan(mcp, 0x19FF0D4C, f0d, 8);
uint8_t f0b[8];
if (isSd || isBt) {
uint8_t mins = (aus4TrackTimeSec / 60) % 10;
uint8_t secs = aus4TrackTimeSec % 60;
f0b[0] = aus4PlayMode ? aus4PlayMode : 0xE4;
f0b[1] = (aus4TrackNumber > 0) ? (aus4TrackNumber & 0xFF) : 0x01;
f0b[2] = 0x00;
f0b[3] = 0x04;
f0b[4] = 0x00;
f0b[5] = 0x7D;
f0b[6] = uint8_t(0x7D + mins);
f0b[7] = uint8_t(0x7D + secs);
} else {
memset(f0b, 0xFF, 8); // Для Radio и AUX в дампе идет FF..FF
}
aus4SendCan(mcp, 0x19FF0B4C, f0b, 8);
}
// 2. Цикл 1000 мс: Секундомер и системные флаги ГУ
if (now - last1000ms >= 1000) {
last1000ms = now;
if ((isSd || isBt) && aus4Title[0] != '\0') {
if (aus4TrackTimeSec < 9 * 60 + 59) aus4TrackTimeSec++;
}
const uint8_t f00[8] = {0x55,0x00,0x01,0xF0,0xFF,0xFF,0xFF,0xFF};
const uint8_t f01[8] = {0x00,0x00,0x01,0xF0,0xFF,0xFF,0xFF,0xFF};
const uint8_t f02[8] = {0x01,0xFC,0x01,0x00,0x00,0xFF,0xFF,0xFF};
const uint8_t f03[8] = {uint8_t(nightMode ? 0x01 : 0x00),0xF0,0x01,0x00,0xFF,0xFF,0xFF,0xFF};
const uint8_t f04[8] = {0xC1,0xD5,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF};
aus4SendCan(mcp, 0x19FF004C, f00, 8);
aus4SendCan(mcp, 0x19FF014C, f01, 8);
aus4SendCan(mcp, 0x19FF024C, f02, 8);
aus4SendCan(mcp, 0x19FF034C, f03, 8);
aus4SendCan(mcp, 0x19FF044C, f04, 8);
aus4SendCan(mcp, 0x19FF054C, f04, 8);
}
// 3. Цикл 500 мс: UI статус, короткая строка и карусель BAM
if (now - last500ms >= 500) {
last500ms = now;
uint8_t f09[8];
if (active) {
f09[0] = uint8_t(0x7D + constrain(aus4Volume32, 1, 32));
f09[1] = 0xFC;
f09[2] = (isSd || isBt) ? 0xF2 : 0xFF;
f09[3] = 0xFC;
f09[4] = 0xC1;
f09[5] = 0xFF;
f09[6] = isBt ? 0x20 : aus4SourceCode; // AUX=0x50 как в дампе, BT->0x20
f09[7] = 0xFF;
} else {
const uint8_t t[8] = {0x8F,0xFC,0xFF,0xFF,0xC0,0xFF,0x00,0xFF};
memcpy(f09, t, 8);
}
aus4SendCan(mcp, 0x19FF094C, f09, 8);
if (isRadio) {
const uint8_t d[7] = {0x26,0xFC,0xFF,0xFF,0xFF, uint8_t(isFm ? 'F' : 'A'), 'M'};
aus4SendCan(mcp, 0x19FF0E4C, d, 7);
} else if (!active) {
const uint8_t d[5] = {0xFF,0xFC,0xFF,0xFF,0xFF};
aus4SendCan(mcp, 0x19FF0E4C, d, 5);
}
uint8_t d1[8];
memset(d1, 0x20, 8);
if (isSd || isBt) {
char buf[12];
uint8_t trk = (aus4TrackNumber > 0) ? aus4TrackNumber : 1;
snprintf(buf, sizeof(buf), "%02u  %u:%02u",
trk, (aus4TrackTimeSec / 60) % 10, aus4TrackTimeSec % 60);
size_t l = strlen(buf);
memcpy(d1, buf, l < 8 ? l : 8);
} else if (isAux) {
memcpy(d1, "AUX     ", 8);
} else if (isRadio) {
size_t l = strnlen(aus4ShortStatus, 8);
memcpy(d1, aus4ShortStatus, l);
}
aus4SendCan(mcp, 0x18FFD14C, d1, 8);
if (!aus4Bam.active) {
uint8_t tag = 0x04;
uint8_t flag = sendChangedFlag ? 0xFD : 0xFC;
sendChangedFlag = false;
const char* line = " ";
uint8_t trk = (aus4TrackNumber > 0) ? aus4TrackNumber : 1;
uint8_t m1 = 0x7C, m2 = trk, m3 = 0x00;
if (isSd || isBt || isAux) {
if (bamPhase == 0)      { tag = 0x04; line = aus4Title;  m1 = 0x7C; }
else if (bamPhase == 1) { tag = 0x05; line = aus4Album;  m1 = 0x7C; }
else                    { tag = 0x0A; line = aus4Artist; m1 = 0x90; }
bamPhase = (bamPhase + 1) % 3;
} else if (isRadio) {
if (bamPhase == 0)      { tag = 0x20; line = aus4ShortStatus; }
else if (bamPhase == 1) { tag = 0x24; line = aus4FreqStr; }
else                    { tag = 0x2A; line = aus4Title; }
m1 = 0xFF; m2 = 0xFF; m3 = 0xFF;
bamPhase = (bamPhase + 1) % 3;
} else {
bamPhase = 0;
m1 = 0xFF; m2 = 0xFF; m3 = 0xFF;
}
aus4StartBam(mcp, 0x18ECFF4C, 0x18EBFF4C, tag, flag, m1, m2, m3, line);
}
}
if (now - last5000ms >= 5000) {
last5000ms = now;
const uint8_t hb[8] = {0xFF,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF};
aus4SendCan(mcp, 0x18EC174C, hb, 8);
}
}
// --- Расширенный активный опросник Raise (Master-режим для магнитолы) ---
inline void raiseSendFrame(HardwareSerial& uart, uint8_t cmd, const uint8_t* payload, uint8_t len) {
if (len > 30) return;
uint8_t frame[36];
frame[0] = 0x2E;
frame[1] = cmd;
frame[2] = len;
uint8_t sum = cmd + len;
for (uint8_t i = 0; i < len; i++) {
frame[3 + i] = payload[i];
sum += payload[i];
}
frame[3 + len] = (uint8_t)(sum ^ 0xFF);
uart.write(frame, len + 4);
}
inline void raisePollK2401(HardwareSerial& uart, bool accActive) {
static bool initialized = false;
static unsigned long lastPollMs = 0;
static uint8_t pollStep = 0;
if (!accActive) {
initialized = false;
return;
}
unsigned long now = millis();
if (!initialized) {
const uint8_t initPayload[2] = { 0x01, 0x01 };
raiseSendFrame(uart, 0x81, initPayload, 2);
initialized = true;
lastPollMs = now;
return;
}
// Опрос каждые 200 мс по расширенному списку команд Raise VW PQ
if (now - lastPollMs >= 200) {
lastPollMs = now;
const uint8_t reqIds[8] = { 0xC0, 0xC2, 0xC3, 0x70, 0x71, 0xC4, 0xC5, 0x30 };
uint8_t req[2] = { reqIds[pollStep], 0x00 };
raiseSendFrame(uart, 0x90, req, 2);
pollStep = (pollStep + 1) & 0x07;
}
}
