#include <SPI.h>
#include <mcp2515.h>
#include "driver/twai.h"
#include <WiFi.h>
#include <WebServer.h>
#include <Preferences.h>
#include <math.h>

struct RaiseLogEntry;

const char* AP_SSID = "Scania_Bridge";
const char* AP_PASS = "12345678";
WebServer server(80);
Preferences prefs;

#define MCP_CS_PIN   15
#define SPI_SCK_PIN  18
#define SPI_MISO_PIN 19
#define SPI_MOSI_PIN 23
#define TWAI_TX_PIN  GPIO_NUM_4
#define TWAI_RX_PIN  GPIO_NUM_5
#define PIN_OUT_ACC  25
#define PIN_OUT_ILL  26
#define PIN_OUT_REV  27
#define ACC_OFF_DELAY_MS   4000
#define USB_TX_INTERVAL_MS 150
#define TLM_TIMEOUT_MS     3000

MCP2515 *mcp2515 = nullptr;
struct can_frame canMsgScania;

struct ScaniaState {
  bool ign_on = false;
  bool acc_radio_mode = false;
  bool engine_running = false;
  bool ill_on = false;
  bool rev_on = false;
  bool park_brake = false;
  bool brake_pedal = false;
  bool clutch_pedal = false;
  uint8_t speed_kmh = 0;
  uint8_t cruise_set_kmh = 0;
  float ambient_temp_c = 20.0f;
  float baro_kpa = 100.0f;
  uint16_t axle_weight_kg[3] = {0, 0, 0};
  uint32_t total_distance_m = 0;
  uint32_t trip_distance_m = 0;
  uint8_t ill_percent = 100;
  uint8_t lights_mask = 0;
  uint32_t can_rx_count = 0;
} truck;

// Данные от Android-приложения по UART (строка TLM:spd=..;rpm=..;temp=..;odo=..).
// Если свежие (не старше TLM_TIMEOUT_MS) — используются в JSON, EOBD и Raise.
struct TlmOverride {
  bool valid = false;
  bool hasSpd = false, hasRpm = false, hasTemp = false, hasOdo = false;
  bool hasFuel = false, hasVolt = false, hasDoor = false, hasGear = false;
  bool hasCoolant = false, hasOilP = false, hasAir1 = false, hasAir2 = false;
  float spd = 0, rpm = 0, temp = 0, odo = 0;
  float fuel = 0, volt = 0, coolant = 0, oilP = 0, air1 = 0, air2 = 0;
  int8_t gear = 0;
  uint8_t doorMask = 0;
  unsigned long lastUpdate = 0;
} tlmOv;

#define TLM_MAX_FIELDS 24
struct TlmField { char name[10]; float value; };
TlmField tlmFields[TLM_MAX_FIELDS];
int tlmFieldCount = 0;

void tlmSetField(const char* name, float v) {
  for (int i = 0; i < tlmFieldCount; i++) {
    if (strncmp(tlmFields[i].name, name, 9) == 0) { tlmFields[i].value = v; return; }
  }
  if (tlmFieldCount < TLM_MAX_FIELDS) {
    strncpy(tlmFields[tlmFieldCount].name, name, 9);
    tlmFields[tlmFieldCount].name[9] = '\0';
    tlmFields[tlmFieldCount].value = v;
    tlmFieldCount++;
  }
}

bool tlmFresh() {
  return tlmOv.valid && (millis() - tlmOv.lastUpdate) < TLM_TIMEOUT_MS;
}


struct BridgeConfig {
  uint8_t icl_mode = 1;
  char custom_text[36] = "SCANIA R440";
  bool speed_override = false;
  uint8_t test_speed_kmh = 60;
  bool test_engine_on = false;
  bool force_acc = false;
  bool force_ill = false;
  bool force_rev = false;
} cfg;

struct MediaState {
  uint8_t source = 0x01;
  uint8_t volume = 18;
  bool muted = false;
  char station[9] = "        ";
  char freq[9]    = "        ";
  char title[192] = "";
  uint8_t scrollOffset = 0;
} media;

struct RaiseState {
  uint32_t rxFrames = 0;
  uint32_t checksumErrors = 0;
  uint32_t malformedFrames = 0;
  uint32_t unhandledFrames = 0;
  uint8_t lastCmd = 0;
  uint8_t lastLen = 0;
  uint8_t lastData[16] = {0};
  uint8_t lastDataLen = 0;
  char lastFrameHex[144] = "нет данных";
  unsigned long lastRxTime = 0;
  bool linkActive = false;
  bool sourceValid = false;
  uint8_t sourceCode = 0xFF;
  uint8_t mediaType = 0xFF;
  bool bandValid = false;
  uint8_t band = 0xFF;
  uint16_t frequency = 0;
  uint8_t preset = 0xFF;
  unsigned long lastBandTime = 0;
  uint8_t volumeRaw = 0;
  uint32_t txFrames = 0;
  uint32_t requests = 0;
  uint32_t unsupportedRequests = 0;
  uint8_t lastRequest = 0xFF;
  uint8_t lastRequestSub = 0xFF;
  uint8_t lastTxCmd = 0;
  char lastTxHex[96] = "нет данных";
} raiseState;

struct RaiseVehicleState {
  bool speedValid = false;
  uint16_t speedCentiKmh = 0;
  unsigned long speedCanTime = 0;
  bool ambientTempValid = false;
  int16_t ambientTempDeciC = 0;
  unsigned long ambientTempCanTime = 0;
  bool odometerValid = false;
  uint32_t odometerKm = 0;
  unsigned long odometerCanTime = 0;
  bool reverseValid = false;
  bool reverse = false;
  unsigned long reverseCanTime = 0;
  bool parkBrakeValid = false;
  bool parkBrake = false;
  unsigned long parkBrakeCanTime = 0;
  bool nearLightsValid = false;
  bool nearLights = false;
  unsigned long nearLightsCanTime = 0;
  unsigned long lastVehicleInfoTxTime = 0;
  uint32_t vehicleInfoTxCount = 0;
  uint8_t lastVehicleInfoPayload[13] = {0};
  char lastVehicleInfoHex[96] = "нет данных";
  unsigned long lastBasicStatusTxTime = 0;
  uint32_t basicStatusTxCount = 0;
  uint8_t lastBasicStatus = 0xFF;
} raiseVehicle;

bool raiseTestDoorEnabled = true;
bool raiseTestAcEnabled = true;
uint32_t raiseDoorInfoTxCount = 0;
uint32_t raiseAcInfoTxCount = 0;
char raiseDoorInfoHex[24] = "нет данных";
char raiseAcInfoHex[32] = "нет данных";

#define RAISE_LOG_CAPACITY 3072
#define RAISE_LOG_DATA_MAX 16
#define RAISE_LOG_RX      0x00
#define RAISE_LOG_TX      0x40
#define RAISE_LOG_RX_RAW  0x80
#define RAISE_LOG_RX_BAD  0xC0
struct __attribute__((packed)) RaiseLogEntry {
  uint8_t timestampMs[3];
  uint8_t meta;
  uint8_t data[RAISE_LOG_DATA_MAX];
};
static_assert(sizeof(RaiseLogEntry) == 20, "RaiseLogEntry must stay compact");
static RaiseLogEntry raiseLog[RAISE_LOG_CAPACITY];
uint16_t raiseLogHead = 0;
uint16_t raiseLogCount = 0;
uint32_t raiseLogOverwritten = 0;
uint32_t raiseLogStartMs = 0;
bool raiseLogActive = false;

uint8_t androidSourceCode = 0xFF;

unsigned long lastIgnActiveTime = 0;
unsigned long ignTurnedOnTime = 0;
bool prevIgnOn = false;
unsigned long lastUsbTxTime = 0;
unsigned long lastUsbRxTime = 0;
uint32_t usbCmdRxCount = 0;
unsigned long lastAus100msTime = 0;
unsigned long lastAus500msTime = 0;
unsigned long lastAus1000msTime = 0;
unsigned long lastTextBamTime = 0;
uint32_t canTxFailCount = 0;
uint8_t bamTxData[42];
uint8_t bamTxPackets = 0, bamTxPacket = 0;
unsigned long bamNextPacketAt = 0;
bool bamTxActive = false;
bool previousTextSourceActive = false;
uint8_t lastTextSource = 0xFF;
uint8_t ausCyclePhase = 0;
char usbRxBuf[256];
uint8_t usbRxIdx = 0;

void loadSettings() {
  prefs.begin("scania_cfg", true);
  cfg.icl_mode = 1;
  String ct = prefs.getString("ctext", "SCANIA R440");
  strncpy(cfg.custom_text, ct.c_str(), sizeof(cfg.custom_text) - 1);
  cfg.custom_text[sizeof(cfg.custom_text) - 1] = '\0';
  prefs.end();
}

void saveSettings() {
  prefs.begin("scania_cfg", false);
  prefs.putUChar("icl_mode", cfg.icl_mode);
  prefs.putString("ctext", cfg.custom_text);
  prefs.end();
}

void clearAndroidText() {
  memset(media.station, ' ', 8);
  media.station[8] = '\0';
  memset(media.title, 0, sizeof(media.title));
  media.scrollOffset = 0;
}

void clearRadioText() {
  clearAndroidText();
  memset(media.freq, ' ', 8);
  media.freq[8] = '\0';
}

void processUsbCommand(const char *line) {
  usbCmdRxCount++;
  lastUsbRxTime = millis();

  if (strncmp(line, "SRC:", 4) == 0) {
    int src = constrain(atoi(line + 4), 0, 255);
    androidSourceCode = (uint8_t)src;
    if (androidSourceCode != 1) clearAndroidText();
    lastTextBamTime = millis() - 500;
    return;
  }

  if (strncmp(line, "TXT:", 4) == 0) {
    if (androidSourceCode != 1) return;
    const char *payload = line + 4;
    const char *p1 = strchr(payload, '|');
    if (p1 == nullptr) return;
    const char *p2 = strchr(p1 + 1, '|');
    if (p2 == nullptr) return;

    size_t stationLen = (size_t)(p1 - payload);
    for (int i = 0; i < 8; i++) media.station[i] = (i < (int)stationLen) ? payload[i] : ' ';
    media.station[8] = '\0';

    const char *newTitle = p2 + 1;
    if (strncmp(media.title, newTitle, sizeof(media.title) - 1) != 0) {
      strncpy(media.title, newTitle, sizeof(media.title) - 1);
      media.title[sizeof(media.title) - 1] = '\0';
      media.scrollOffset = 0;
    }
    lastTextBamTime = millis() - 500;
    return;
  }

  // TLM:spd=..;rpm=..;temp=..;odo=..;fuel=..;volt=..;door=..;gear=..;clt=..;oil=..;air1=..;air2=..
    if (strncmp(line, "TLM:", 4) == 0) {
    const char* p = line + 4;
    bool gotAny = false;
    while (p && *p) {
      const char* eq = strchr(p, '=');
      if (!eq) break;
      const char* semi = strchr(eq, ';');
      int keyLen = (int)(eq - p);
      if (keyLen > 9) keyLen = 9;
      char keyBuf[10];
      strncpy(keyBuf, p, keyLen);
      keyBuf[keyLen] = '\0';

      int valLen = semi ? (int)(semi - eq - 1) : (int)strlen(eq + 1);
      if (valLen < 0) valLen = 0;
      if (valLen > 31) valLen = 31;
      char valBuf[32];
      strncpy(valBuf, eq + 1, valLen);
      valBuf[valLen] = '\0';
      float fval = atof(valBuf);

      if (keyLen > 0) {
        tlmSetField(keyBuf, fval);
        gotAny = true;
      }
      if (strcmp(keyBuf, "spd") == 0) { tlmOv.spd = fval; tlmOv.hasSpd = true; }
      else if (strcmp(keyBuf, "rpm") == 0) { tlmOv.rpm = fval; tlmOv.hasRpm = true; }
      else if (strcmp(keyBuf, "temp") == 0) { tlmOv.temp = fval; tlmOv.hasTemp = true; }
      else if (strcmp(keyBuf, "odo") == 0) { tlmOv.odo = fval; tlmOv.hasOdo = true; }

      p = semi ? semi + 1 : nullptr;
    }
    if (gotAny) { tlmOv.valid = true; tlmOv.lastUpdate = millis(); }
    return;
  }
}

void handleUsbBridge(unsigned long now, bool acc_active, bool ill_active, bool rev_active) {
  while (Serial.available()) {
    char c = (char)Serial.read();
    if (c == '\n' || c == '\r') {
      if (usbRxIdx > 0) {
        usbRxBuf[usbRxIdx] = '\0';
        processUsbCommand(usbRxBuf);
        usbRxIdx = 0;
      }
    } else if (usbRxIdx < sizeof(usbRxBuf) - 1) {
      usbRxBuf[usbRxIdx++] = c;
    } else {
      usbRxIdx = 0;
    }
  }

  if (now - lastUsbTxTime >= USB_TX_INTERVAL_MS) {
    lastUsbTxTime = now;
    bool fresh = tlmFresh();
    float spdF  = (fresh && tlmOv.hasSpd)  ? tlmOv.spd  : (float)(cfg.speed_override ? cfg.test_speed_kmh : truck.speed_kmh);
    float rpmF  = (fresh && tlmOv.hasRpm)  ? tlmOv.rpm  : 0.0f;
    float tempF = (fresh && tlmOv.hasTemp) ? tlmOv.temp : truck.ambient_temp_c;
    float odoF  = (fresh && tlmOv.hasOdo)  ? tlmOv.odo  : (truck.total_distance_m / 1000.0f);
    float fuelF = (fresh && tlmOv.hasFuel) ? tlmOv.fuel : 0.0f;
    float voltF = (fresh && tlmOv.hasVolt) ? tlmOv.volt : 0.0f;

        if (!fresh) tlmFieldCount = 0;
    Serial.printf("{\"ign\":%d,\"eng\":%d,\"spd\":%.1f,\"cc\":%d,\"rpm\":%.1f,"
                  "\"temp\":%.1f,\"baro\":%.1f,"
                  "\"ax0\":%d,\"ax1\":%d,\"ax2\":%d,\"odo\":%.1f,\"trip\":%lu,"
                  "\"ill_pct\":%d,\"acc\":%d,\"ill\":%d,\"rev\":%d,\"brk\":%d,"
                  "\"lmask\":%d,\"ped_b\":%d,\"ped_c\":%d",
                  truck.ign_on ? 1 : 0, truck.engine_running ? 1 : 0, spdF,
                  truck.cruise_set_kmh, rpmF,
                  tempF, truck.baro_kpa,
                  truck.axle_weight_kg[0], truck.axle_weight_kg[1], truck.axle_weight_kg[2],
                  odoF, (unsigned long)(truck.trip_distance_m / 100UL),
                  truck.ill_percent, acc_active ? 1 : 0, ill_active ? 1 : 0,
                  rev_active ? 1 : 0, truck.park_brake ? 1 : 0,
                  truck.lights_mask, truck.brake_pedal ? 1 : 0, truck.clutch_pedal ? 1 : 0);
    if (fresh) {
      for (int i = 0; i < tlmFieldCount; i++) {
        const char* n = tlmFields[i].name;
        if (strcmp(n, "spd") == 0 || strcmp(n, "rpm") == 0 ||
            strcmp(n, "temp") == 0 || strcmp(n, "odo") == 0) continue;
        Serial.printf(",\"tlm_%s\":%.2f", n, tlmFields[i].value);
      }
    }
    Serial.println("}");
  }
}

bool sendCanExt(uint32_t id, uint8_t dlc, const uint8_t *data) {
  if (mcp2515 == nullptr || dlc > 8) return false;
  struct can_frame f = {};
  f.can_id = id | CAN_EFF_FLAG;
  f.can_dlc = dlc;
  memcpy(f.data, data, dlc);
  auto result = mcp2515->sendMessage(&f);
  if (result != MCP2515::ERROR_OK) { canTxFailCount++; return false; }
  return true;
}

size_t utf8ToCp1251(const char *src, uint8_t *dst, size_t maxOut) {
  size_t i = 0, out = 0;
  while (src[i] != '\0' && out < maxOut) {
    uint8_t c = (uint8_t)src[i];
    if (c < 0x80) {
      dst[out++] = (c >= 0x20) ? c : 0x20;
      i++;
    } else if ((c == 0xD0 || c == 0xD1) && src[i + 1] != '\0') {
      uint8_t c2 = (uint8_t)src[i + 1];
      if (c == 0xD0) {
        if (c2 == 0x81) dst[out++] = 0xA8;
        else if (c2 >= 0x90 && c2 <= 0xBF) dst[out++] = c2 + 0x30;
        else dst[out++] = 0x20;
      } else {
        if (c2 == 0x91) dst[out++] = 0xB8;
        else if (c2 >= 0x80 && c2 <= 0x8F) dst[out++] = c2 + 0x70;
        else dst[out++] = 0x20;
      }
      i += 2;
    } else {
      if ((c & 0xE0) == 0xC0) i += 2;
      else if ((c & 0xF0) == 0xE0) i += 3;
      else if ((c & 0xF8) == 0xF0) i += 4;
      else i++;
      dst[out++] = 0x20;
    }
  }
  return out;
}

void startAus4BamCp1251(uint8_t fieldTag, const uint8_t *cpData, size_t strLen) {
  if (bamTxActive) return;
  if (strLen > 34) strLen = 34;
  uint8_t totalBytes = 5 + (uint8_t)strLen;
  bamTxPackets = (totalBytes + 6) / 7;
  memset(bamTxData, 0xFF, sizeof(bamTxData));
  bamTxData[0] = fieldTag;
  bamTxData[1] = 0xFC;
  bamTxData[2] = 0xFF;
  bamTxData[3] = 0xFF;
  bamTxData[4] = 0xFF;
  if (strLen) memcpy(&bamTxData[5], cpData, strLen);
  uint8_t bamHdr[8] = {0x20, totalBytes, 0x00, bamTxPackets, 0xFF, 0x0E, 0xFF, 0x01};
  if (sendCanExt(0x18ECFF4C, 8, bamHdr)) {
    bamTxPacket = 1;
    bamNextPacketAt = millis() + 20;
    bamTxActive = true;
  }
}

void serviceAus4Bam(unsigned long now) {
  if (!bamTxActive || (long)(now - bamNextPacketAt) < 0) return;
  uint8_t dt[8];
  dt[0] = bamTxPacket;
  for (uint8_t b = 0; b < 7; b++) dt[b + 1] = bamTxData[(bamTxPacket - 1) * 7 + b];
  if (!sendCanExt(0x18EBFF4C, 8, dt)) { bamTxActive = false; return; }
  bamTxPacket++;
  if (bamTxPacket > bamTxPackets) bamTxActive = false;
  else bamNextPacketAt = now + 20;
}

bool isRadioSource(uint8_t src) {
  return src == 0x01 || src == 0x0A;
}

bool hasTextSource(uint8_t src) {
  return isRadioSource(src);
}

const char *raiseBandName(uint8_t band) {
  switch (band) {
    case 0x00: return "FM";
    case 0x01: return "FM1";
    case 0x02: return "FM2";
    case 0x03: return "FM3";
    case 0x10: return "AM";
    case 0x11: return "AM1";
    case 0x12: return "AM2";
    case 0x13: return "AM3";
    default: return "не определён";
  }
}

void processAus4Emulation(unsigned long now) {
  serviceAus4Bam(now);
  if (cfg.icl_mode == 0 || !truck.ign_on || mcp2515 == nullptr) return;

  if (now - ignTurnedOnTime < 2000) {
    if (now - lastAus500msTime >= 500) {
      lastAus500msTime = now;
      const uint8_t d_wake[6] = {0xFF, 0xFD, 0xFF, 0xFF, 0xFF, 0xFF};
      sendCanExt(0x19FF0E4C, 6, d_wake);
    }
    return;
  }

  uint8_t cpLong[192], cpStation[8], cpFreq[8];
  memset(cpStation, 0x20, sizeof(cpStation));
  memset(cpFreq, 0x20, sizeof(cpFreq));
  size_t titleLen = utf8ToCp1251(media.title, cpLong, sizeof(cpLong));
  size_t stationLen = utf8ToCp1251(media.station, cpStation, sizeof(cpStation));
  size_t freqLen = utf8ToCp1251(media.freq, cpFreq, sizeof(cpFreq));

  if (now - lastAus100msTime >= 100) {
    lastAus100msTime = now;
    const uint8_t d_ff[8] = {0xFF,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF};
    const uint8_t d_0d4c[8] = {0x41,0x45,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF};
    sendCanExt(0x19FF074C, 8, d_ff);
    sendCanExt(0x19FF0B4C, 8, d_ff);
    sendCanExt(0x19FF0D4C, 8, d_0d4c);
  }

  if (media.source != lastTextSource) {
    lastTextSource = media.source;
    ausCyclePhase = 0;
    media.scrollOffset = 0;
    lastTextBamTime = now - 500;
  }

  if (now - lastAus500msTime >= 500) {
    lastAus500msTime = now;
    if (media.source == 0x01) {
      const uint8_t d_fm[7] = {0x26,0xFC,0xFF,0xFF,0xFF,'F','M'};
      sendCanExt(0x19FF0E4C, 7, d_fm);
    } else if (media.source == 0x00) {
      const uint8_t d_standby[5] = {0xFF,0xFC,0xFF,0xFF,0xFF};
      sendCanExt(0x19FF0E4C, 5, d_standby);
    } else {
      const uint8_t d_on[6] = {0xFF,0xFD,0xFF,0xFF,0xFF,0xFF};
      sendCanExt(0x19FF0E4C, 6, d_on);
    }
  }

  if (now - lastAus1000msTime >= 1000) {
    lastAus1000msTime = now;
    const uint8_t d_00[8] = {0x55,0x00,0x01,0xF0,0xFF,0xFF,0xFF,0xFF};
    const uint8_t d_01[8] = {0x00,0x00,0x00,0xF0,0xFF,0xFF,0xFF,0xFF};
    const uint8_t d_02[8] = {0x01,0xFC,0x01,0x00,0x00,0xFF,0xFF,0xFF};
    const uint8_t d_03[8] = {0x00,0xF0,0x01,0x00,0xFF,0xFF,0xFF,0xFF};
    const uint8_t d_04[8] = {0xC1,0xD5,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF};
    sendCanExt(0x19FF004C,8,d_00); sendCanExt(0x19FF014C,8,d_01);
    sendCanExt(0x19FF024C,8,d_02); sendCanExt(0x19FF034C,8,d_03);
    sendCanExt(0x19FF044C,8,d_04); sendCanExt(0x19FF054C,8,d_04);

    uint8_t volByte = (uint8_t)(0x7D + constrain(media.volume, 1, 32));
    uint8_t muteByte = media.muted ? 0xFD : 0xFC;
    uint8_t d_09[8] = {volByte,muteByte,0xFF,0xFC,0xC1,0xFF,media.source,0xFF};
    sendCanExt(0x19FF094C,8,d_09);

    bool textActive = hasTextSource(media.source);
    if (textActive) {
      uint8_t shortText[8];
      memset(shortText, ' ', sizeof(shortText));
      if (media.source == 0x01) {
        memcpy(shortText, cpStation, 8);
      } else {
        char amShort[9];
        snprintf(amShort, sizeof(amShort), "AM %.5s", media.freq);
        memcpy(shortText, amShort, 8);
      }
      sendCanExt(0x18FFD14C,8,shortText);
      previousTextSourceActive = true;
    } else if (previousTextSourceActive) {
      const uint8_t blank[8] = {' ',' ',' ',' ',' ',' ',' ',' '};
      sendCanExt(0x18FFD14C,8,blank);
      previousTextSourceActive = false;
    }
  }

  if (!bamTxActive && hasTextSource(media.source) && now - lastTextBamTime >= 500) {
    lastTextBamTime = now;
    const uint8_t *data = cpFreq;
    size_t len = freqLen;
    uint8_t tag = 0x24;

    if (media.source == 0x01) {
      if (ausCyclePhase == 0) {
        tag = 0x20; data = cpStation; len = stationLen;
      } else if (ausCyclePhase == 1) {
        tag = 0x24; data = cpFreq; len = freqLen;
      } else {
        tag = 0x2A;
        if (titleLen > 34) {
          size_t maxOffset = titleLen - 34;
          if (media.scrollOffset > maxOffset) media.scrollOffset = 0;
          data = cpLong + media.scrollOffset;
          len = 34;
        } else {
          data = cpLong;
          len = titleLen;
        }
      }
    } else {
      static uint8_t cpBand[8];
      memset(cpBand, ' ', sizeof(cpBand));
      const char *bandLabel = raiseBandName(raiseState.band);
      utf8ToCp1251(bandLabel, cpBand, sizeof(cpBand));
      if (ausCyclePhase == 0) { tag = 0x26; data = cpBand; len = strlen(bandLabel); }
      else { tag = 0x24; data = cpFreq; len = freqLen; }
    }

    if (len > 34) len = 34;
    if (len > 0) startAus4BamCp1251(tag, data, len);

    if (media.source == 0x01 && ausCyclePhase == 2 && titleLen > 34) {
      size_t maxOffset = titleLen - 34;
      media.scrollOffset = (media.scrollOffset < maxOffset) ? (media.scrollOffset + 1) : 0;
    }
    uint8_t cycleCount = (media.source == 0x01) ? 3 : 2;
    ausCyclePhase = (ausCyclePhase + 1) % cycleCount;
  }
}

uint32_t getRaiseLogTimestampMs(const RaiseLogEntry &entry) {
  return (uint32_t)entry.timestampMs[0] |
         ((uint32_t)entry.timestampMs[1] << 8) |
         ((uint32_t)entry.timestampMs[2] << 16);
}

void recordRaiseLog(uint8_t eventType, const uint8_t *data, uint8_t length) {
  if (!raiseLogActive || data == nullptr || length == 0) return;

  RaiseLogEntry &entry = raiseLog[raiseLogHead];
  const uint32_t elapsed = millis() - raiseLogStartMs;
  entry.timestampMs[0] = (uint8_t)(elapsed & 0xFF);
  entry.timestampMs[1] = (uint8_t)((elapsed >> 8) & 0xFF);
  entry.timestampMs[2] = (uint8_t)((elapsed >> 16) & 0xFF);

  const uint8_t kind = eventType & 0xC0;
  const bool framed = (kind != RAISE_LOG_RX_RAW && length >= 4 && data[0] == 0x2E);
  const uint8_t *storedData = framed ? data + 1 : data;
  const uint8_t storedLength = (length > (uint8_t)(RAISE_LOG_DATA_MAX + (framed ? 1 : 0)))
      ? RAISE_LOG_DATA_MAX : (uint8_t)(length - (framed ? 1 : 0));

  entry.meta = (uint8_t)(kind | (length & 0x3F));
  memcpy(entry.data, storedData, storedLength);
  if (storedLength < RAISE_LOG_DATA_MAX)
    memset(entry.data + storedLength, 0, RAISE_LOG_DATA_MAX - storedLength);

  raiseLogHead = (uint16_t)((raiseLogHead + 1U) % RAISE_LOG_CAPACITY);
  if (raiseLogCount < RAISE_LOG_CAPACITY) raiseLogCount++;
  else raiseLogOverwritten++;
}

void startRaiseLogCapture() {
  raiseLogHead = 0;
  raiseLogCount = 0;
  raiseLogOverwritten = 0;
  raiseLogStartMs = millis();
  raiseLogActive = true;
}

void stopRaiseLogCapture() {
  raiseLogActive = false;
}

uint8_t calcRaiseChecksum(const uint8_t *buf, uint8_t lenWithCmdAndLen) {
  uint8_t sum = 0;
  for (uint8_t i = 0; i < lenWithCmdAndLen; i++) sum += buf[i];
  return (uint8_t)(sum ^ 0xFF);
}

void sendRaisePacket(uint8_t cmd, const uint8_t *payload, uint8_t payloadLen) {
  uint8_t frame[36];
  if (payloadLen > 30) return;
  frame[0] = 0x2E;
  frame[1] = cmd;
  frame[2] = payloadLen;
  for (uint8_t i = 0; i < payloadLen; i++) frame[3 + i] = payload[i];
  frame[3 + payloadLen] = calcRaiseChecksum(&frame[1], payloadLen + 2);
  const uint8_t frameLen = payloadLen + 4;
  Serial2.write(frame, frameLen);
  recordRaiseLog(RAISE_LOG_TX, frame, frameLen);

  raiseState.txFrames++;
  raiseState.lastTxCmd = cmd;
  size_t pos = 0;
  raiseState.lastTxHex[0] = '\0';
  for (uint8_t i = 0; i < frameLen && pos + 4 < sizeof(raiseState.lastTxHex); i++) {
    int n = snprintf(raiseState.lastTxHex + pos, sizeof(raiseState.lastTxHex) - pos,
                     (i + 1 < frameLen) ? "%02X " : "%02X", frame[i]);
    if (n > 0) pos += (size_t)n;
  }
}

void sendRaiseAck(uint8_t value) {
  Serial2.write(&value, 1);
  recordRaiseLog(RAISE_LOG_TX, &value, 1);
}

void sendRaiseVehicleInfo() {
  const unsigned long now = millis();
  bool fresh = tlmFresh();

  uint16_t rpm = 0;
  if (fresh && tlmOv.hasRpm) {
    rpm = (uint16_t)constrain((int)(tlmOv.rpm + 0.5f), 0, 8000);
  }

  uint16_t voltageCenti = 0;
  if (fresh && tlmOv.hasVolt && tlmOv.volt > 0.0f) {
    voltageCenti = (uint16_t)constrain((int)(tlmOv.volt * 100.0f + 0.5f), 0, 65000);
  }

  uint8_t fuelLevel = 0;
  if (fresh && tlmOv.hasFuel && tlmOv.fuel >= 0.0f) {
    fuelLevel = (uint8_t)constrain((int)(tlmOv.fuel + 0.5f), 0, 255);
  }

  uint16_t speedCenti = 0;
  if (fresh && tlmOv.hasSpd) {
    speedCenti = (uint16_t)constrain((int)(tlmOv.spd * 100.0f + 0.5f), 0, 25000);
  } else if (raiseVehicle.speedValid && (now - raiseVehicle.speedCanTime) <= 1500UL) {
    speedCenti = raiseVehicle.speedCentiKmh;
  }

  int16_t tempDeci = 0;
  if (fresh && tlmOv.hasTemp) {
    tempDeci = (int16_t)lroundf(tlmOv.temp * 10.0f);
  } else if (raiseVehicle.ambientTempValid && (now - raiseVehicle.ambientTempCanTime) <= 5000UL) {
    tempDeci = raiseVehicle.ambientTempDeciC;
  }

  uint32_t odoKm = 0;
  if (fresh && tlmOv.hasOdo) {
    odoKm = (uint32_t)constrain((long)(tlmOv.odo + 0.5f), 0L, 0xFFFFFFL);
  } else if (raiseVehicle.odometerValid) {
    odoKm = raiseVehicle.odometerKm;
  }
  if (odoKm > 0xFFFFFFUL) odoKm = 0xFFFFFFUL;
  const uint16_t tempRaw = (uint16_t)tempDeci;

  const uint8_t payload[13] = {
    0x02,
    (uint8_t)(rpm >> 8), (uint8_t)rpm,
    (uint8_t)(speedCenti >> 8), (uint8_t)speedCenti,
    (uint8_t)(voltageCenti >> 8), (uint8_t)voltageCenti,
    (uint8_t)(tempRaw >> 8), (uint8_t)tempRaw,
    (uint8_t)(odoKm >> 16), (uint8_t)(odoKm >> 8), (uint8_t)odoKm,
    fuelLevel
  };

  sendRaisePacket(0x41, payload, sizeof(payload));
  memcpy(raiseVehicle.lastVehicleInfoPayload, payload, sizeof(payload));
  size_t pos = 0;
  raiseVehicle.lastVehicleInfoHex[0] = '\0';
  for (uint8_t i = 0; i < sizeof(payload); i++) {
    int n = snprintf(raiseVehicle.lastVehicleInfoHex + pos,
                     sizeof(raiseVehicle.lastVehicleInfoHex) - pos,
                     (uint8_t)(i + 1U) < (uint8_t)sizeof(payload) ? "%02X " : "%02X", payload[i]);
    if (n > 0) pos += (size_t)n;
  }
  raiseVehicle.vehicleInfoTxCount++;
  raiseVehicle.lastVehicleInfoTxTime = now;
}

void sendRaiseDoorInfo() {
  uint8_t doorByte = (tlmFresh() && tlmOv.hasDoor) ? tlmOv.doorMask : 0x00;
  const uint8_t payload[2] = { 0x01, doorByte };
  sendRaisePacket(0x41, payload, sizeof(payload));
  raiseDoorInfoTxCount++;
  snprintf(raiseDoorInfoHex, sizeof(raiseDoorInfoHex), "01 %02X", doorByte);
}

void sendRaiseWarningInfo() {
  bool fresh = tlmFresh();
  uint8_t warnMask = 0x00;
  if (fresh && tlmOv.hasFuel && tlmOv.fuel > 0.0f && tlmOv.fuel < 50.0f) warnMask |= 0x80; // Мало топлива (<50 л)
  if (fresh && tlmOv.hasVolt && tlmOv.volt > 5.0f && tlmOv.volt < 22.0f) warnMask |= 0x40; // Низкий заряд АКБ (<22 В)
  const uint8_t payload[2] = { 0x03, warnMask };
  sendRaisePacket(0x41, payload, sizeof(payload));
}

void sendRaiseClimateInfo() {
  const uint8_t payload[5] = { 0x00, 0x00, 0x00, 0x00, 0x00 };
  sendRaisePacket(0x21, payload, sizeof(payload));
  raiseAcInfoTxCount++;
  snprintf(raiseAcInfoHex, sizeof(raiseAcInfoHex), "00 00 00 00 00");
}

bool buildRaiseBasicStatus(uint8_t &status) {
  const unsigned long now = millis();
  if (!raiseVehicle.reverseValid || (now - raiseVehicle.reverseCanTime) > 2500UL) return false;
  if (!raiseVehicle.parkBrakeValid || (now - raiseVehicle.parkBrakeCanTime) > 1500UL) return false;
  if (!raiseVehicle.nearLightsValid || (now - raiseVehicle.nearLightsCanTime) > 2500UL) return false;
  status = 0;
  if (raiseVehicle.reverse)         status |= 0x01; // Задний ход
  if (raiseVehicle.parkBrake)       status |= 0x02; // Стояночный тормоз
  if (raiseVehicle.nearLights)      status |= 0x04; // Ближний свет
  if ((truck.lights_mask & 8) != 0) status |= 0x08; // Дальний свет
  if (truck.brake_pedal)            status |= 0x10; // Педаль тормоза
  if (truck.clutch_pedal)           status |= 0x20; // Педаль сцепления
  return true;
}

void sendRaiseBasicStatus() {
  uint8_t status = 0;
  if (!buildRaiseBasicStatus(status)) return;
  const uint8_t payload[1] = { status };
  sendRaisePacket(0x24, payload, sizeof(payload));
  raiseVehicle.lastBasicStatus = status;
  raiseVehicle.basicStatusTxCount++;
  raiseVehicle.lastBasicStatusTxTime = millis();
}

void sendRaiseIllumination() {
  bool illOn = (truck.ign_on && truck.ill_on) || cfg.force_ill;
  uint8_t level = illOn ? 0xFF : 0x00;
  const uint8_t payload[1] = { level };
  sendRaisePacket(0x14, payload, sizeof(payload));
}

void serviceRaiseVehicleTelemetry(unsigned long now) {
  if ((now - raiseVehicle.lastVehicleInfoTxTime) >= 250UL) {
    sendRaiseVehicleInfo();
    if (raiseTestDoorEnabled) sendRaiseDoorInfo();
    if (raiseTestAcEnabled) sendRaiseClimateInfo();
    sendRaiseWarningInfo();
    sendRaiseIllumination();
  }
  if ((now - raiseVehicle.lastBasicStatusTxTime) >= 100UL) sendRaiseBasicStatus();
}


void setRaiseFrequency(uint8_t band, uint16_t rawFrequency) {
  const bool isFmBand = (band <= 0x03);
  const bool isAmBand = (band >= 0x10 && band <= 0x13);
  if (!isFmBand && !isAmBand) return;

  raiseState.band = band;
  raiseState.bandValid = true;
  raiseState.frequency = rawFrequency;
  raiseState.lastBandTime = millis();

  memset(media.freq, ' ', 8);
  media.freq[8] = '\0';
  char formatted[16];
  if (isFmBand) {
    snprintf(formatted, sizeof(formatted), "%.2f", rawFrequency / 100.0f);
    media.source = 0x01;
  } else {
    snprintf(formatted, sizeof(formatted), "%u", rawFrequency);
    media.source = 0x0A;
  }
  strncpy(media.freq, formatted, sizeof(media.freq) - 1);
  media.freq[sizeof(media.freq) - 1] = '\0';
  lastTextBamTime = millis() - 500;
}

void formatRaiseFrameHex(const uint8_t *frame, uint8_t length) {
  size_t pos = 0;
  raiseState.lastFrameHex[0] = '\0';
  for (uint8_t i = 0; i < length && pos + 4 < sizeof(raiseState.lastFrameHex); i++) {
    int written = snprintf(raiseState.lastFrameHex + pos,
                           sizeof(raiseState.lastFrameHex) - pos,
                           (i + 1 < length) ? "%02X " : "%02X", frame[i]);
    if (written > 0) pos += (size_t)written;
  }
}

void processRaisePacket(const uint8_t *frame, uint8_t frameLen) {
  const uint8_t cmd = frame[1];
  const uint8_t len = frame[2];
  const uint8_t *data = &frame[3];

  raiseState.rxFrames++;
  raiseState.lastCmd = cmd;
  raiseState.lastLen = len;
  raiseState.lastRxTime = millis();
  raiseState.linkActive = true;
  raiseState.lastDataLen = (len > sizeof(raiseState.lastData)) ? sizeof(raiseState.lastData) : len;
  if (raiseState.lastDataLen) memcpy(raiseState.lastData, data, raiseState.lastDataLen);
  formatRaiseFrameHex(frame, frameLen);

  switch (cmd) {
    case 0x81:
      break;
        case 0x90:
      if (len >= 1) {
        raiseState.requests++;
        raiseState.lastRequest = data[0];
        raiseState.lastRequestSub = (len >= 2) ? data[1] : 0xFF;
        if (data[0] == 0x41 && len >= 2) {
          if (data[1] == 0x01)      sendRaiseDoorInfo();
          else if (data[1] == 0x02) sendRaiseVehicleInfo();
          else if (data[1] == 0x03) sendRaiseWarningInfo();
        } else if (data[0] == 0x24) {
          sendRaiseBasicStatus();
        }
      }
      break;
    case 0xC0:
      if (len >= 2) {
        raiseState.sourceValid = true;
        raiseState.sourceCode = data[0];
        raiseState.mediaType = data[1];
      }
      break;
    case 0xC2:
      if (len >= 4) {
        const bool knownBand = (data[0] <= 0x03) || (data[0] >= 0x10 && data[0] <= 0x13);
        if (knownBand) {
          raiseState.preset = data[3];
          raiseState.band = data[0];
          raiseState.bandValid = true;
          raiseState.frequency = (uint16_t)data[1] | ((uint16_t)data[2] << 8);
          raiseState.lastBandTime = millis();
          setRaiseFrequency(data[0], raiseState.frequency);
        }
      }
      break;
    case 0xC4:
      if (len >= 1) {
        raiseState.volumeRaw = (uint8_t)(data[0] & 0x7F);
        media.muted = ((data[0] & 0x80) != 0);
        media.volume = (uint8_t)(1 + (((uint16_t)raiseState.volumeRaw * 31 + 63) / 127));
      }
      break;
    case 0xA0:
    case 0xA6:
    case 0xC1:
    case 0xC3:
    case 0xC6:
      break;
    default:
      raiseState.unhandledFrames++;
      break;
  }
}

void handleRadioUart() {
  static uint8_t rxBuf[48];
  static uint8_t rxIdx = 0;
  static uint8_t packetLen = 0;
  static unsigned long lastByteTime = 0;

  unsigned long now = millis();
  if (rxIdx > 0 && (now - lastByteTime) > 25) {
    recordRaiseLog(RAISE_LOG_RX_RAW, rxBuf, rxIdx);
    rxIdx = 0;
    packetLen = 0;
    raiseState.malformedFrames++;
  }

  while (Serial2.available()) {
    uint8_t b = (uint8_t)Serial2.read();
    lastByteTime = millis();

    if (rxIdx == 0) {
      if (b != 0x2E) {
        recordRaiseLog(RAISE_LOG_RX_RAW, &b, 1);
        continue;
      }
      rxBuf[0] = b;
      rxIdx = 1;
      packetLen = 0;
      continue;
    }

    if (rxIdx >= sizeof(rxBuf)) {
      recordRaiseLog(RAISE_LOG_RX_RAW, rxBuf, rxIdx);
      rxIdx = 0;
      packetLen = 0;
      raiseState.malformedFrames++;
      if (b == 0x2E) { rxBuf[0] = b; rxIdx = 1; }
      continue;
    }

    rxBuf[rxIdx++] = b;

    if (rxIdx == 3) {
      packetLen = (uint8_t)(rxBuf[2] + 4);
      if (packetLen < 4 || packetLen > sizeof(rxBuf)) {
        recordRaiseLog(RAISE_LOG_RX_RAW, rxBuf, rxIdx);
        rxIdx = 0;
        packetLen = 0;
        raiseState.malformedFrames++;
        if (b == 0x2E) { rxBuf[0] = b; rxIdx = 1; }
      }
      continue;
    }

    if (packetLen > 0 && rxIdx >= packetLen) {
      uint8_t expectedChecksum = calcRaiseChecksum(&rxBuf[1], (uint8_t)(packetLen - 2));
      if (rxBuf[packetLen - 1] == expectedChecksum) {
        recordRaiseLog(RAISE_LOG_RX, rxBuf, packetLen);
        sendRaiseAck(0xFF);
        processRaisePacket(rxBuf, packetLen);
      } else {
        recordRaiseLog(RAISE_LOG_RX_BAD, rxBuf, packetLen);
        raiseState.checksumErrors++;
        formatRaiseFrameHex(rxBuf, packetLen);
        raiseState.lastCmd = rxBuf[1];
        raiseState.lastLen = rxBuf[2];
        raiseState.lastRxTime = millis();
        sendRaiseAck(0xF0);
      }
      rxIdx = 0;
      packetLen = 0;
    }
  }
}

void parseScaniaCAN(const struct can_frame &frame) {
  truck.can_rx_count++;
  uint32_t id = frame.can_id & CAN_EFF_MASK;

  switch (id) {
    case 0x0CFF3127:
      if (frame.can_dlc >= 4) {
        if (frame.data[2] == 0x00 && frame.data[3] == 0xC0) {
          truck.ign_on = true;
          lastIgnActiveTime = millis();
        } else if (frame.data[2] == 0xFF) {
          truck.ign_on = false;
        }
      }
      break;

    case 0x0CFF6327:
      if (frame.can_dlc >= 3) {
        uint8_t b0 = frame.data[0];
        truck.acc_radio_mode = (b0 == 0x3D || b0 == 0x3C || b0 == 0x30 || b0 == 0x34);
        truck.engine_running = (b0 == 0x34);
        if (truck.acc_radio_mode || truck.engine_running) {
          lastIgnActiveTime = millis();
        }
      }
      break;

    case 0x18D0FF17:
      if (frame.can_dlc >= 1 && frame.data[0] <= 250) {
        truck.ill_percent = (uint8_t)(frame.data[0] * 0.4f);
      }
      break;

    case 0x18FFB11E:
      if (frame.can_dlc >= 8) {
        uint8_t rev_bits = (frame.data[1] >> 4) & 0x03;
        truck.rev_on = (rev_bits == 0x01);
        if (rev_bits <= 1) {
          raiseVehicle.reverseValid = true;
          raiseVehicle.reverse = (rev_bits == 1);
          raiseVehicle.reverseCanTime = millis();
        } else {
          raiseVehicle.reverseValid = false;
        }

        bool pos_lights_on = ((frame.data[6] & 0x10) != 0);
        bool drl_active    = ((frame.data[4] & 0x05) != 0);
        bool dipped_on     = (((frame.data[0] >> 2) & 0x03) == 0x01);
        bool main_beam_on  = ((frame.data[0] & 0x03) == 0x01);
        bool beams_on      = (dipped_on || main_beam_on);

        truck.ill_on = (pos_lights_on && !drl_active) || beams_on;

        uint8_t dipped_bits = (frame.data[0] >> 2) & 0x03;
        if (dipped_bits <= 1) {
          raiseVehicle.nearLightsValid = true;
          raiseVehicle.nearLights = dipped_on;
          raiseVehicle.nearLightsCanTime = millis();
        } else {
          raiseVehicle.nearLightsValid = false;
        }

        uint8_t mask = 0;
        if (drl_active)    mask |= (1 << 0);
        if (pos_lights_on) mask |= (1 << 1);
        if (dipped_on)     mask |= (1 << 2);
        if (main_beam_on)  mask |= (1 << 3);
        if (truck.rev_on)  mask |= (1 << 4);
        truck.lights_mask = mask;
      }
      break;

    case 0x18FEF127:
      if (frame.can_dlc >= 6) {
        uint16_t raw_speed = ((uint16_t)frame.data[2] << 8) | frame.data[1];
        if (raw_speed < 0xFA00) {
          truck.speed_kmh = (uint8_t)((raw_speed / 256.0f) + 0.5f);
          raiseVehicle.speedCentiKmh = (uint16_t)(((uint32_t)raw_speed * 100U + 128U) / 256U);
          raiseVehicle.speedValid = true;
          raiseVehicle.speedCanTime = millis();
        } else {
          truck.speed_kmh = 0;
          raiseVehicle.speedValid = false;
        }
        uint8_t park_bits = (frame.data[0] >> 2) & 0x03;
        if (park_bits <= 1) {
          raiseVehicle.parkBrakeValid = true;
          raiseVehicle.parkBrake = (park_bits == 1);
          raiseVehicle.parkBrakeCanTime = millis();
        } else {
          raiseVehicle.parkBrakeValid = false;
        }
        truck.park_brake   = (park_bits == 0x01);
        truck.brake_pedal  = (((frame.data[3] >> 4) & 0x03) == 0x01);
        truck.clutch_pedal = (((frame.data[3] >> 6) & 0x03) == 0x01);
        truck.cruise_set_kmh = (frame.data[5] < 0xFA) ? frame.data[5] : 0;
      }
      break;

    case 0x18FEF527:
      if (frame.can_dlc >= 5) {
        if (frame.data[0] < 0xFA) truck.baro_kpa = frame.data[0] * 0.5f;
        uint16_t raw_temp = ((uint16_t)frame.data[4] << 8) | frame.data[3];
        if (raw_temp < 0xFA00) {
          truck.ambient_temp_c = (raw_temp * 0.03125f) - 273.0f;
          raiseVehicle.ambientTempDeciC = (int16_t)lroundf(truck.ambient_temp_c * 10.0f);
          raiseVehicle.ambientTempValid = true;
          raiseVehicle.ambientTempCanTime = millis();
        }
      }
      break;

    case 0x18FEEA2F:
      if (frame.can_dlc >= 3) {
        uint16_t raw_w = ((uint16_t)frame.data[2] << 8) | frame.data[1];
        uint16_t kg = (raw_w < 0xFA00) ? (uint16_t)(raw_w * 0.5f) : 0;
        if (frame.data[0] == 0x0F) truck.axle_weight_kg[0] = kg;
        else if (frame.data[0] == 0x1F) truck.axle_weight_kg[1] = kg;
        else if (frame.data[0] == 0x2F) truck.axle_weight_kg[2] = kg;
      }
      break;

    case 0x18FEC1EE:
      if (frame.can_dlc >= 8) {
        uint32_t tot = ((uint32_t)frame.data[3] << 24) | ((uint32_t)frame.data[2] << 16) |
                       ((uint32_t)frame.data[1] << 8)  | (uint32_t)frame.data[0];
        uint32_t trp = ((uint32_t)frame.data[7] << 24) | ((uint32_t)frame.data[6] << 16) |
                       ((uint32_t)frame.data[5] << 8)  | (uint32_t)frame.data[4];
        if (tot < 0xFA000000UL) {
          truck.total_distance_m = tot * 5UL;
          raiseVehicle.odometerKm = truck.total_distance_m / 1000UL;
          raiseVehicle.odometerValid = true;
          raiseVehicle.odometerCanTime = millis();
        }
        if (trp < 0xFA000000UL) truck.trip_distance_m  = trp * 5UL;
      }
      break;
  }
}

void handleEOBD() {
  uint8_t activeSpeed = cfg.speed_override ? cfg.test_speed_kmh : truck.speed_kmh;
  bool activeEngine   = cfg.speed_override ? cfg.test_engine_on : truck.engine_running;
  bool fresh = tlmFresh();

  twai_message_t rx_msg;
  while (twai_receive(&rx_msg, 0) == ESP_OK) {
    if (!rx_msg.extd && (rx_msg.identifier == 0x7DF || rx_msg.identifier == 0x7E0)) {
      if (rx_msg.data_length_code >= 3 && rx_msg.data[1] == 0x01) {
        uint8_t pid = rx_msg.data[2];
        twai_message_t tx_msg = {};
        tx_msg.identifier = 0x7E8;
        tx_msg.extd = 0;
        tx_msg.data_length_code = 8;

        switch (pid) {
          case 0x00:
            tx_msg.data[0] = 0x06; tx_msg.data[1] = 0x41; tx_msg.data[2] = 0x00;
            tx_msg.data[3] = 0x08; tx_msg.data[4] = 0x18;
            twai_transmit(&tx_msg, pdMS_TO_TICKS(5));
            break;
          case 0x0D: {
            uint8_t spd;
            if (fresh && tlmOv.hasSpd) {
              float s = tlmOv.spd;
              if (s < 0) s = 0;
              if (s > 250) s = 250;
              spd = (uint8_t)(s + 0.5f);
            } else {
              spd = activeSpeed;
            }
            tx_msg.data[0] = 0x03; tx_msg.data[1] = 0x41; tx_msg.data[2] = 0x0D;
            tx_msg.data[3] = spd;
            twai_transmit(&tx_msg, pdMS_TO_TICKS(5));
            break;
          }
          case 0x0C: {
            uint16_t rpm_val;
            if (fresh && tlmOv.hasRpm) {
              float r = tlmOv.rpm;
              if (r < 0) r = 0;
              if (r > 8000) r = 8000;
              rpm_val = (uint16_t)(r * 4.0f + 0.5f);
            } else {
              rpm_val = activeEngine ? (650 * 4) : 0;
            }
            tx_msg.data[0] = 0x04; tx_msg.data[1] = 0x41; tx_msg.data[2] = 0x0C;
            tx_msg.data[3] = (rpm_val >> 8) & 0xFF;
            tx_msg.data[4] = rpm_val & 0xFF;
            twai_transmit(&tx_msg, pdMS_TO_TICKS(5));
            break;
          }
          case 0x05: {
            uint8_t tempOut;
            if (fresh && tlmOv.hasTemp) {
              float t = tlmOv.temp + 40.0f;
              if (t < 0) t = 0;
              if (t > 255) t = 255;
              tempOut = (uint8_t)(t + 0.5f);
            } else {
              tempOut = activeEngine ? (85 + 40) : ((int8_t)truck.ambient_temp_c + 40);
            }
            tx_msg.data[0] = 0x03; tx_msg.data[1] = 0x41; tx_msg.data[2] = 0x05;
            tx_msg.data[3] = tempOut;
            twai_transmit(&tx_msg, pdMS_TO_TICKS(5));
            break;
          }
          case 0x42: {
            uint16_t volt_mv = activeEngine ? 14200 : 12400;
            tx_msg.data[0] = 0x04; tx_msg.data[1] = 0x41; tx_msg.data[2] = 0x42;
            tx_msg.data[3] = (volt_mv >> 8) & 0xFF;
            tx_msg.data[4] = volt_mv & 0xFF;
            twai_transmit(&tx_msg, pdMS_TO_TICKS(5));
            break;
          }
        }
      }
    }
  }
}

const char INDEX_HTML[] PROGMEM = R"rawliteral(
<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Scania R440 Bridge v8</title><style>
body{font-family:sans-serif;background:#121417;color:#e4e6eb;margin:0;padding:12px}
h2{font-size:16px;margin:0 0 10px;color:#00e676;border-bottom:1px solid #2c3035;padding-bottom:5px}
.card{background:#1c1f24;border-radius:8px;padding:12px;margin-bottom:10px}
.grid{display:grid;grid-template-columns:1fr 1fr;gap:8px}
.item{background:#252930;padding:8px;border-radius:6px;min-width:0}
.lbl{font-size:11px;color:#90959e}.val{font-size:15px;font-weight:700;margin-top:2px;overflow-wrap:anywhere}
.on{color:#00e676}.off{color:#868e96}.warn{color:#fcc419}
label{display:block;font-size:12px;margin:8px 0 3px;color:#adb5bd}
input[type=range]{width:100%}.row{display:flex;gap:12px;margin-top:8px}
.chk{display:flex;align-items:center;gap:8px;margin:6px 0;font-size:13px}
.mono{font-family:monospace;font-size:12px;color:#00e676;word-break:break-all}
button,.download{background:#374151;color:#fff;border:0;border-radius:6px;padding:9px 11px;font-size:12px;text-decoration:none;cursor:pointer;display:inline-block}button:active,.download:active{opacity:.7}
</style></head><body>
<div class="card"><h2>Scania CAN / диагностика</h2><div class="grid">
<div class="item"><div class="lbl">Зажигание / мотор</div><div class="val" id="ign_eng">-</div></div>
<div class="item"><div class="lbl">Скорость (CAN / HUD)</div><div class="val" id="spd">-</div></div>
<div class="item"><div class="lbl">Обороты (RPM)</div><div class="val" id="rpm">-</div></div>
<div class="item"><div class="lbl">Выходы +12V</div><div class="val" id="outs">-</div></div>
<div class="item"><div class="lbl">Температура / давление</div><div class="val" id="tmp_baro">-</div></div>
<div class="item"><div class="lbl">Оси 1 / 2 / 3 (т)</div><div class="val" id="axles">-</div></div>
<div class="item"><div class="lbl">Одометр / подсветка</div><div class="val" id="odo_ill">-</div></div>
<div class="item"><div class="lbl">CAN Scania пакетов</div><div class="val" id="can_cnt">0</div></div>
<div class="item"><div class="lbl">USB Android</div><div class="val" id="usb_st">-</div></div>
<div class="item"><div class="lbl">TLM от Android</div><div class="val" id="tlm_st">-</div></div>
<div class="item"><div class="lbl">TLM поля из Android</div><div class="val" id="tlm_fields">-</div></div>
</div></div>

<div class="card"><h2>Радио: Raise VW(PQ) → Scania CAN</h2><div class="grid">
<div class="item"><div class="lbl">Режим на Scania CAN</div><div class="val" id="radio_src">-</div></div>
<div class="item"><div class="lbl">C0 — источник магнитолы</div><div class="val" id="raise_src">-</div></div>
<div class="item"><div class="lbl">Диапазон / банк</div><div class="val" id="radio_band">-</div></div>
<div class="item"><div class="lbl">Частота от Raise</div><div class="val" id="radio_freq">-</div></div>
<div class="item"><div class="lbl">Громкость / mute</div><div class="val" id="radio_vol">-</div></div>
<div class="item"><div class="lbl">Короткий текст от Android</div><div class="val" id="radio_station">-</div></div>
<div class="item"><div class="lbl">Длинный RDS-текст от Android</div><div class="val" id="radio_title">-</div></div>
</div>
<div class="item" style="margin-top:8px"><div class="lbl">Raise UART RX: принятые / CRC / некорректные / неизвестные</div><div class="val" id="raise_stats">-</div></div>
<div class="item" style="margin-top:8px"><div class="lbl">Raise TX: пакеты / запросы / запросы без подтверждённых данных</div><div class="val" id="raise_tx_stats">-</div></div>
<div class="item" style="margin-top:8px"><div class="lbl">Автоданные автомобиля в Raise VW(PQ)</div><div class="val" id="raise_vehicle">-</div></div>
<div class="item" style="margin-top:8px"><div class="lbl">Данные автомобиля по Raise VW(PQ)</div><div class="val" id="raise_vehicle_packet">-</div></div>
<div class="item" style="margin-top:8px"><div class="lbl">Дополнительные потоки Raise VW(PQ)</div>
<div class="chk"><input type="checkbox" id="raise_door_on" checked onchange="setRaiseOptions()"> 0x41/01 двери/безопасность (00 00)</div>
<div class="chk"><input type="checkbox" id="raise_ac_on" checked onchange="setRaiseOptions()"> 0x21 климат (00 00 00 00 00)</div>
<div class="val" id="raise_extra_stats">-</div></div>
<div class="item" style="margin-top:8px"><div class="lbl">Последний кадр Raise RX (HEX)</div><div class="mono" id="raise_last">-</div></div>
<div class="item" style="margin-top:8px"><div class="lbl">Последний кадр Raise TX (HEX)</div><div class="mono" id="raise_last_tx">-</div></div>
<div class="item" style="margin-top:8px"><div class="lbl">Текущая короткая строка Scania</div><div class="mono" id="icl_str">-</div></div>
<div class="lbl" style="margin-top:8px">Scania всегда остаётся в режиме радио. C0 — только диагностика; C2 обновляет последнюю известную частоту. Raise VW(PQ): 0x41/02, 0x41/01 и 0x21 каждые 250 мс, 0x24 каждые 100 мс. При свежем TLM от Android (строка TLM:spd=...;rpm=...;temp=...;odo=...) значения spd/rpm/temp/odo передаются в JSON, EOBD и Raise; при отсутствии — локальные данные CAN для spd/temp/odo и заглушка 650 об/мин в EOBD.</div>
</div>

<div class="card"><h2>Журнал Raise UART RX/TX</h2>
<div class="lbl">Буфер — 3072 события (~2 минуты). Хранится в RAM.</div>
<div class="item" style="margin-top:8px"><div class="val" id="raise_log_state">Запись остановлена</div></div>
<div class="row">
<button type="button" onclick="raiseLogAction('start')">Начать запись</button>
<button type="button" onclick="raiseLogAction('stop')">Остановить</button>
<a class="download" href="/raise-log.csv" onclick="return confirm('Скачать журнал?')">Скачать CSV</a>
</div></div>

<div class="card"><h2>Тест HUD и выходов +12V</h2>
<div class="chk"><input type="checkbox" id="spd_ov" onchange="sendCfg()"> Эмуляция скорости для HUD</div>
<div class="chk"><input type="checkbox" id="eng_ov" onchange="sendCfg()"> Эмуляция 650 об/мин</div>
<label>Скорость HUD: <b id="spd_val">60</b> км/ч</label>
<input type="range" id="spd_rng" min="0" max="150" value="60" oninput="document.getElementById('spd_val').innerText=this.value" onchange="sendCfg()">
<div class="row">
<label><input type="checkbox" id="f_acc" onchange="sendCfg()"> ACC</label>
<label><input type="checkbox" id="f_ill" onchange="sendCfg()"> ILL</label>
<label><input type="checkbox" id="f_rev" onchange="sendCfg()"> REV</label>
</div></div>
<script>
function updateStatus(){
fetch('/api/status').then(r=>r.json()).then(d=>{
 document.getElementById('ign_eng').innerHTML=`<span class="${d.ign?'on':'off'}">IGN:${d.ign?1:0}</span> / <span class="${d.eng?'on':'off'}">ENG:${d.eng?1:0}</span>`;
 document.getElementById('spd').innerText=`${d.spd} / ${d.hud_spd} км/ч`;
 document.getElementById('rpm').innerText=`${d.rpm.toFixed(0)} об/мин`;
 document.getElementById('outs').innerHTML=`<span class="${d.acc?'on':'off'}">ACC:${d.acc?1:0}</span> <span class="${d.ill?'on':'off'}">ILL:${d.ill?1:0}</span> <span class="${d.rev?'warn':'off'}">REV:${d.rev?1:0}</span>`;
 document.getElementById('tmp_baro').innerText=`${d.temp.toFixed(1)}°C | ${d.baro.toFixed(0)} кПа`;
 document.getElementById('axles').innerText=`${(d.ax0/1000).toFixed(2)} / ${(d.ax1/1000).toFixed(2)} / ${(d.ax2/1000).toFixed(2)}`;
 document.getElementById('odo_ill').innerText=`${d.odo} км | ${d.ill_pct}%`;
 document.getElementById('can_cnt').innerText=d.can_cnt;
 document.getElementById('usb_st').innerHTML=d.usb_ok?`<span class="on">АКТИВНА (${d.usb_cnt})</span>`:`<span class="off">Ожидание (${d.usb_cnt})</span>`;
 document.getElementById('tlm_st').innerHTML=d.tlm_active?`<span class="on">свежий (${d.tlm_age_ms} мс) spd=${d.tlm_spd.toFixed(1)} rpm=${d.tlm_rpm.toFixed(0)} temp=${d.tlm_temp.toFixed(1)} odo=${d.tlm_odo.toFixed(0)}</span>`:`<span class="off">нет</span>`;
 const tf=Object.keys(d).filter(k=>k.startsWith('tlm_')&&!['tlm_active','tlm_age_ms','tlm_spd','tlm_rpm','tlm_temp','tlm_odo'].includes(k));
 document.getElementById('tlm_fields').innerText=tf.length?tf.map(k=>k.substring(4)+'='+Number(d[k]).toFixed(2)).join('  '):'-';
 document.getElementById('radio_src').innerText=d.radio_src;
 document.getElementById('raise_src').innerText=d.src_valid?`0x${d.src_code.toString(16).padStart(2,'0').toUpperCase()} / media 0x${d.media_type.toString(16).padStart(2,'0').toUpperCase()}`:'ещё не получен';
 document.getElementById('radio_band').innerText=d.radio_band;
 document.getElementById('radio_freq').innerText=d.freq.trim() || '-';
 document.getElementById('radio_vol').innerText=`Scania ${d.volume}/32 | Raise C4 raw ${d.volume_raw}/127 | ${d.muted?'MUTE':'звук'}`;
 document.getElementById('radio_station').innerText=d.station.trim() || '-';
 document.getElementById('radio_title').innerText=d.title || '-';
 document.getElementById('raise_stats').innerText=`${d.raise_rx} / ${d.raise_crc} / ${d.raise_bad} / ${d.raise_unhandled} | ${d.raise_link?'LINK':'без LINK'}`;
 document.getElementById('raise_tx_stats').innerText=`${d.raise_tx} TX / ${d.raise_requests} запросов / ${d.raise_unsupported_req} без подтв.`;
 document.getElementById('raise_vehicle').innerText=`0x41/02 ×${d.raise_info_tx}: RPM=${d.raise_rpm} | Скорость=${d.raise_speed.toFixed(2)} | Наруж.темп.=${d.raise_temp.toFixed(1)}°C | Одометр=${d.raise_odo} км | 0x24=${d.raise_basic.toString(16).padStart(2,'0').toUpperCase()}`;
 document.getElementById('raise_vehicle_packet').innerText=`Последний payload: ${d.raise_info_hex}`;
 document.getElementById('raise_extra_stats').innerText=`0x41/01 TX: ${d.raise_door_tx} | 0x21 TX: ${d.raise_ac_tx}`;
 document.getElementById('raise_log_state').innerText=`${d.raise_log_active?'ЗАПИСЬ ИДЁТ':'Запись остановлена'} — ${d.raise_log_count}/${d.raise_log_capacity}, перезаписано: ${d.raise_log_overwritten}, ${(d.raise_log_age/1000).toFixed(1)} с`;
 document.getElementById('raise_last').innerText=d.raise_last;
 document.getElementById('raise_last_tx').innerText=d.raise_last_tx;
 document.getElementById('icl_str').innerText=d.icl_str;
}).catch(()=>{});}
function raiseLogAction(a){fetch('/api/log?action='+a).then(r=>r.text()).then(updateStatus);}
function setRaiseOptions(){const p=new URLSearchParams({door:document.getElementById('raise_door_on').checked?1:0,ac:document.getElementById('raise_ac_on').checked?1:0});fetch('/api/raise-options?'+p);}
function sendCfg(){const p=new URLSearchParams({spd_ov:document.getElementById('spd_ov').checked?1:0,eng_ov:document.getElementById('eng_ov').checked?1:0,spd_val:document.getElementById('spd_rng').value,f_acc:document.getElementById('f_acc').checked?1:0,f_ill:document.getElementById('f_ill').checked?1:0,f_rev:document.getElementById('f_rev').checked?1:0});fetch('/api/set?'+p);}
setInterval(updateStatus,500);updateStatus();
</script></body></html>
)rawliteral";

void appendJsonString(char *dst, size_t capacity, size_t &pos, const char *value) {
  if (pos + 1 >= capacity) return;
  dst[pos++] = '"';
  while (*value && pos + 8 < capacity) {
    uint8_t c = (uint8_t)*value++;
    if (c == '"' || c == '\\') { dst[pos++] = '\\'; dst[pos++] = (char)c; }
    else if (c < 0x20) {
      int n = snprintf(dst + pos, capacity - pos, "\\u%04X", c);
      if (n > 0) pos += (size_t)n;
    } else { dst[pos++] = (char)c; }
  }
  if (pos + 1 < capacity) dst[pos++] = '"';
  dst[pos] = '\0';
}

void setupWebServer() {
  managePowerState(millis(), true);
  server.on("/", HTTP_GET, []() { server.send_P(200, "text/html", INDEX_HTML); });

    server.on("/api/status", HTTP_GET, []() {
    unsigned long now = millis();
    bool acc_out = truck.ign_on || truck.acc_radio_mode || cfg.force_acc ||
                   (lastIgnActiveTime > 0 && (now - lastIgnActiveTime < ACC_OFF_DELAY_MS));
    bool ill_out = (acc_out && truck.ill_on) || cfg.force_ill;
    bool rev_out = (acc_out && truck.rev_on) || cfg.force_rev;
    bool fresh = tlmFresh();
    float rpmF = (fresh && tlmOv.hasRpm) ? tlmOv.rpm : 0.0f;
    uint8_t hud_spd = cfg.speed_override ? cfg.test_speed_kmh : truck.speed_kmh;
    bool usb_ok = (lastUsbRxTime > 0 && (now - lastUsbRxTime < 5000));
    const char *radioSrc = (media.source == 0x01) ? "FM" : ((media.source == 0x0A) ? "AM" : "нет радио");
    const char *bandName = raiseState.bandValid ? raiseBandName(raiseState.band) : "не получен";
    char iclShort[9]; memset(iclShort, ' ', 8); iclShort[8] = '\0';
    if (media.source == 0x01) memcpy(iclShort, media.station, 8);
    else if (media.source == 0x0A) snprintf(iclShort, sizeof(iclShort), "AM %.5s", media.freq);
    char json[3600];
    size_t pos = 0;
    pos += (size_t)snprintf(json + pos, sizeof(json) - pos,
      "{\"ign\":%d,\"eng\":%d,\"spd\":%d,\"hud_spd\":%d,\"rpm\":%.1f,\"acc\":%d,\"ill\":%d,\"rev\":%d,"
      "\"temp\":%.1f,\"baro\":%.1f,\"ax0\":%d,\"ax1\":%d,\"ax2\":%d,\"odo\":%lu,\"ill_pct\":%d,"
      "\"can_cnt\":%lu,\"usb_ok\":%d,\"usb_cnt\":%lu,"
      "\"tlm_active\":%d,\"tlm_age_ms\":%lu,\"tlm_spd\":%.1f,\"tlm_rpm\":%.1f,\"tlm_temp\":%.1f,\"tlm_odo\":%.1f,"
      "\"radio_src\":",
      truck.ign_on?1:0, truck.engine_running?1:0, truck.speed_kmh, hud_spd, rpmF,
      acc_out?1:0, ill_out?1:0, rev_out?1:0, truck.ambient_temp_c, truck.baro_kpa,
      truck.axle_weight_kg[0], truck.axle_weight_kg[1], truck.axle_weight_kg[2],
      (unsigned long)(truck.total_distance_m/1000UL), truck.ill_percent,
      (unsigned long)truck.can_rx_count, usb_ok?1:0, (unsigned long)usbCmdRxCount,
      fresh?1:0, (unsigned long)(tlmOv.valid ? now - tlmOv.lastUpdate : 0),
      tlmOv.hasSpd?tlmOv.spd:0.0f, tlmOv.hasRpm?tlmOv.rpm:0.0f,
      tlmOv.hasTemp?tlmOv.temp:0.0f, tlmOv.hasOdo?tlmOv.odo:0.0f);
    appendJsonString(json, sizeof(json), pos, radioSrc);
    pos += (size_t)snprintf(json + pos, sizeof(json) - pos, ",\"radio_band\":");
    appendJsonString(json, sizeof(json), pos, bandName);
    pos += (size_t)snprintf(json + pos, sizeof(json) - pos,
      ",\"volume\":%u,\"volume_raw\":%u,\"muted\":%d,\"raise_rx\":%lu,\"raise_crc\":%lu,\"raise_bad\":%lu,\"raise_unhandled\":%lu,\"raise_link\":%d,\"raise_cmd\":%u,\"raise_len\":%u,\"raise_tx\":%lu,\"raise_requests\":%lu,\"raise_unsupported_req\":%lu,\"src_valid\":%d,\"src_code\":%u,\"media_type\":%u,\"raise_speed\":%.2f,\"raise_temp\":%.1f,\"raise_odo\":%lu,\"raise_rpm\":%u,\"raise_basic\":%u,\"raise_info_hex\":",
      media.volume, raiseState.volumeRaw, media.muted?1:0,
      (unsigned long)raiseState.rxFrames, (unsigned long)raiseState.checksumErrors,
      (unsigned long)raiseState.malformedFrames, (unsigned long)raiseState.unhandledFrames,
      (raiseState.linkActive && (now - raiseState.lastRxTime) <= 3000UL)?1:0,
      raiseState.lastCmd, raiseState.lastLen,
      (unsigned long)raiseState.txFrames, (unsigned long)raiseState.requests,
      (unsigned long)raiseState.unsupportedRequests,
      raiseState.sourceValid?1:0, raiseState.sourceCode, raiseState.mediaType,
      raiseVehicle.speedCentiKmh / 100.0f,
      raiseVehicle.ambientTempDeciC / 10.0f,
      (unsigned long)(raiseVehicle.odometerValid ? raiseVehicle.odometerKm : 0),
      (unsigned)(raiseVehicle.lastVehicleInfoPayload[1] << 8 | raiseVehicle.lastVehicleInfoPayload[2]),
      raiseVehicle.lastBasicStatus);
    appendJsonString(json, sizeof(json), pos, raiseVehicle.lastVehicleInfoHex);
    pos += (size_t)snprintf(json + pos, sizeof(json) - pos, ",\"station\":");
    appendJsonString(json, sizeof(json), pos, media.station);
    pos += (size_t)snprintf(json + pos, sizeof(json) - pos, ",\"freq\":");
    appendJsonString(json, sizeof(json), pos, media.freq);
    pos += (size_t)snprintf(json + pos, sizeof(json) - pos, ",\"title\":");
    appendJsonString(json, sizeof(json), pos, media.title);
    pos += (size_t)snprintf(json + pos, sizeof(json) - pos, ",\"raise_last\":");
    appendJsonString(json, sizeof(json), pos, raiseState.lastFrameHex);
    pos += (size_t)snprintf(json + pos, sizeof(json) - pos, ",\"raise_last_tx\":");
    appendJsonString(json, sizeof(json), pos, raiseState.lastTxHex);
    pos += (size_t)snprintf(json + pos, sizeof(json) - pos, ",\"icl_str\":");
    appendJsonString(json, sizeof(json), pos, iclShort);
    pos += (size_t)snprintf(json + pos, sizeof(json) - pos,
      ",\"raise_info_tx\":%lu,\"raise_door_tx\":%lu,\"raise_ac_tx\":%lu,"
      "\"raise_log_active\":%d,\"raise_log_count\":%u,\"raise_log_capacity\":%u,"
      "\"raise_log_overwritten\":%lu,\"raise_log_age\":%lu",
      (unsigned long)raiseVehicle.vehicleInfoTxCount,
      (unsigned long)raiseDoorInfoTxCount, (unsigned long)raiseAcInfoTxCount,
      raiseLogActive?1:0, raiseLogCount, RAISE_LOG_CAPACITY,
      (unsigned long)raiseLogOverwritten,
      (unsigned long)(raiseLogActive ? now - raiseLogStartMs :
        (raiseLogCount ? getRaiseLogTimestampMs(raiseLog[(raiseLogHead + RAISE_LOG_CAPACITY - 1U) % RAISE_LOG_CAPACITY]) : 0)));
    if (fresh) {
      for (int i = 0; i < tlmFieldCount && pos + 24 < sizeof(json); i++) {
        pos += (size_t)snprintf(json + pos, sizeof(json) - pos,
          ",\"tlm_%s\":%.2f", tlmFields[i].name, tlmFields[i].value);
      }
    }
    if (pos + 1 < sizeof(json)) { json[pos++] = '}'; json[pos] = '\0'; }
    server.send(200, "application/json", json);
  });

  server.on("/api/log", HTTP_GET, []() {
    const String action = server.arg("action");
    if (action == "start") startRaiseLogCapture();
    else if (action == "stop") stopRaiseLogCapture();
    char r[160]; snprintf(r, sizeof(r), "active=%u,count=%u,overwritten=%lu",
      raiseLogActive?1:0, raiseLogCount, (unsigned long)raiseLogOverwritten);
    server.send(200, "text/plain", r);
  });

  server.on("/raise-log.csv", HTTP_GET, []() {
    server.setContentLength(CONTENT_LENGTH_UNKNOWN);
    server.send(200, "text/csv; charset=utf-8", "");
    server.sendContent("time_ms,dir,len,hex\n");

    uint16_t startIdx = (raiseLogCount < RAISE_LOG_CAPACITY)
        ? 0
        : raiseLogHead;

    char lineBuf[96];
    for (uint16_t i = 0; i < raiseLogCount; i++) {
      uint16_t idx = (uint16_t)((startIdx + i) % RAISE_LOG_CAPACITY);
      const RaiseLogEntry &e = raiseLog[idx];
      uint32_t ts = getRaiseLogTimestampMs(e);
      uint8_t kind = e.meta & 0xC0;
      uint8_t len = e.meta & 0x3F;
      const char *dirStr = (kind == RAISE_LOG_TX) ? "TX" :
                           (kind == RAISE_LOG_RX) ? "RX" :
                           (kind == RAISE_LOG_RX_BAD) ? "RX_CRC_ERR" : "RX_RAW";

      size_t pos = (size_t)snprintf(lineBuf, sizeof(lineBuf), "%lu,%s,%u,",
                                    (unsigned long)ts, dirStr, len);
      bool hasPrefix2E = (kind != RAISE_LOG_RX_RAW && len >= 4);
      if (hasPrefix2E && pos + 4 < sizeof(lineBuf)) {
        pos += (size_t)snprintf(lineBuf + pos, sizeof(lineBuf) - pos, "2E ");
      }
      uint8_t storedCount = hasPrefix2E ? (uint8_t)(len - 1) : len;
      if (storedCount > RAISE_LOG_DATA_MAX) storedCount = RAISE_LOG_DATA_MAX;
      for (uint8_t b = 0; b < storedCount && pos + 4 < sizeof(lineBuf); b++) {
        pos += (size_t)snprintf(lineBuf + pos, sizeof(lineBuf) - pos, "%02X ", e.data[b]);
      }
      if (pos + 2 < sizeof(lineBuf)) {
        lineBuf[pos++] = '\n';
        lineBuf[pos] = '\0';
      }
      server.sendContent(lineBuf);
    }
    server.sendContent("");
  });

  server.on("/api/raise-options", HTTP_GET, []() {
    if (server.hasArg("door")) raiseTestDoorEnabled = (server.arg("door") == "1");
    if (server.hasArg("ac")) raiseTestAcEnabled = (server.arg("ac") == "1");
    server.send(200, "text/plain", "OK");
  });

  server.on("/api/set", HTTP_GET, []() {
    cfg.icl_mode = 1;
    if (server.hasArg("spd_ov"))  cfg.speed_override = (server.arg("spd_ov") == "1");
    if (server.hasArg("eng_ov"))  cfg.test_engine_on = (server.arg("eng_ov") == "1");
    if (server.hasArg("spd_val")) cfg.test_speed_kmh = (uint8_t)constrain(server.arg("spd_val").toInt(), 0, 150);
    if (server.hasArg("f_acc"))   cfg.force_acc = (server.arg("f_acc") == "1");
    if (server.hasArg("f_ill"))   cfg.force_ill = (server.arg("f_ill") == "1");
    if (server.hasArg("f_rev"))   cfg.force_rev = (server.arg("f_rev") == "1");
    server.send(200, "text/plain", "OK");
  });

  server.begin();
}

bool wifiActive = false;
bool lowPowerMode = false;
unsigned long accOffSince = 0;

void managePowerState(unsigned long now, bool acc_active) {
  if (acc_active) {
    accOffSince = 0;
    if (lowPowerMode) {
      setCpuFrequencyMhz(240);
      lowPowerMode = false;
    }
    if (!wifiActive) {
      WiFi.mode(WIFI_AP);
      WiFi.softAP(AP_SSID, AP_PASS);
      wifiActive = true;
    }
  } else {
    if (accOffSince == 0) accOffSince = now;
    // Даём 10 секунд после выключения ACC на дочитывание веб-страницы, затем гасим Wi-Fi и снижаем частоту CPU
    if (now - accOffSince >= 10000UL) {
      if (wifiActive) {
        WiFi.softAPdisconnect(true);
        WiFi.mode(WIFI_OFF);
        wifiActive = false;
      }
      if (!lowPowerMode) {
        setCpuFrequencyMhz(80);
        lowPowerMode = true;
      }
    }
  }
}


void setup() {
  Serial.begin(115200);
  Serial.setTimeout(10);
  Serial2.begin(38400, SERIAL_8N1, 16, 17);
  delay(200);
  loadSettings();
  pinMode(PIN_OUT_ACC, OUTPUT); pinMode(PIN_OUT_ILL, OUTPUT); pinMode(PIN_OUT_REV, OUTPUT);
  digitalWrite(PIN_OUT_ACC, LOW); digitalWrite(PIN_OUT_ILL, LOW); digitalWrite(PIN_OUT_REV, LOW);
  SPI.begin(SPI_SCK_PIN, SPI_MISO_PIN, SPI_MOSI_PIN, MCP_CS_PIN);
  mcp2515 = new MCP2515(MCP_CS_PIN);
  mcp2515->reset();
  mcp2515->setBitrate(CAN_500KBPS, MCP_8MHZ);
  mcp2515->setNormalMode();
  twai_general_config_t g_config = TWAI_GENERAL_CONFIG_DEFAULT(TWAI_TX_PIN, TWAI_RX_PIN, TWAI_MODE_NORMAL);
  twai_timing_config_t t_config = TWAI_TIMING_CONFIG_500KBITS();
  twai_filter_config_t f_config = TWAI_FILTER_CONFIG_ACCEPT_ALL();
  if (twai_driver_install(&g_config, &t_config, &f_config) == ESP_OK) twai_start();
  setupWebServer();
}

void loop() {
  unsigned long now = millis();

  // Всегда слушаем шину Scania CAN, чтобы мгновенно поймать включение зажигания
  if (mcp2515 != nullptr) {
    while (mcp2515->readMessage(&canMsgScania) == MCP2515::ERROR_OK) parseScaniaCAN(canMsgScania);
  }

  if (truck.ign_on && !prevIgnOn) ignTurnedOnTime = now;
  prevIgnOn = truck.ign_on;

  bool acc_active = truck.ign_on || truck.acc_radio_mode || cfg.force_acc ||
                    (lastIgnActiveTime > 0 && (now - lastIgnActiveTime < ACC_OFF_DELAY_MS));
  bool ill_active = (acc_active && truck.ill_on) || cfg.force_ill;
  bool rev_active = (acc_active && truck.rev_on) || cfg.force_rev;

  digitalWrite(PIN_OUT_ACC, acc_active ? HIGH : LOW);
  digitalWrite(PIN_OUT_ILL, ill_active ? HIGH : LOW);
  digitalWrite(PIN_OUT_REV, rev_active ? HIGH : LOW);

  managePowerState(now, acc_active);

  if (wifiActive) {
    server.handleClient();
  }

  if (acc_active) {
    handleRadioUart();
    serviceRaiseVehicleTelemetry(now);
    handleUsbBridge(now, acc_active, ill_active, rev_active);
    processAus4Emulation(now);
    handleEOBD();
  } else {
    // В режиме ожидания ACC очищаем входящие буферы и переводим ядро в лёгкий сон на 15 мс
    while (Serial2.available()) Serial2.read();
    while (Serial.available()) Serial.read();
    delay(15);
  }
}
