#include <SPI.h>
#include <mcp2515.h>
#include "driver/twai.h"
#include <WiFi.h>
#include <WebServer.h>
#include <Preferences.h>
#include <math.h>
#include "aus4_emulator.h"
#include <Update.h>
volatile bool otaInProgress = false;

// ============================================================================
// Scania NTG Bridge & Active Diagnostic Stand (ESP32 + MCP2515 + TWAI)
// Version 10.0
// ============================================================================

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

// --- Состояние автомобиля из CAN ---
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
  bool speed_can_valid = false;
  uint8_t cruise_set_kmh = 0;
  float ambient_temp_c = 20.0f;
  bool temp_can_valid = false;
  float baro_kpa = 100.0f;
  uint16_t axle_weight_kg[3] = {0, 0, 0};
  uint32_t total_distance_m = 0;
  bool odo_can_valid = false;
  uint32_t trip_distance_m = 0;
  uint8_t ill_percent = 100;
  bool night_mode = false;
  int16_t steer_deg = 0;
  uint8_t lights_mask = 0;
  uint32_t can_rx_count = 0;
} truck;

// --- Телеметрия из Android-приложения (TLM:) ---
struct TlmOverride {
  bool valid = false;
  bool hasSpd = false, hasRpm = false, hasTemp = false, hasOdo = false;
  bool hasFuel = false, hasVolt = false, hasDoor = false;
  float spd = 0, rpm = 0, temp = 0, odo = 0, fuel = 0, volt = 0;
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

// --- Конфигурация тестов и активных модулей (включаются по требованию) ---
struct BridgeConfig {
  bool speed_override   = false;
  uint8_t test_speed_kmh = 60;
  bool test_engine_on   = false;
  bool force_ill        = false;
  bool force_rev        = false;
  bool push_ac_raise    = false; // Отправка пакета климата 0x21 в Raise (по умолчанию выкл)
  bool push_door_raise  = true;  // Отправка пакета дверей 0x41/0x01 в Raise
} cfg;

// --- Инспектор USB Serial (TXT: и TLM:) ---
struct UsbInspector {
  uint32_t txtRxCount = 0;
  uint32_t tlmRxCount = 0;
  uint32_t badFormatCount = 0;
  char lastRawTxt[96] = "нет данных";
  char lastRawTlm[96] = "нет данных";
} usbInsp;

// --- Инспектор протокола Raise (уникальные команды RX и TX, включая нерасшифрованные) ---
#define RAISE_CMD_SLOTS 24
struct RaiseCmdStat {
  bool used = false;
  bool isTx = false;
  bool unhandled = false;
  uint8_t cmd = 0;
  uint32_t count = 0;
  unsigned long lastMs = 0;
  char lastHex[64] = "";
};
RaiseCmdStat raiseCmdTable[RAISE_CMD_SLOTS];

void formatHexStr(const uint8_t* data, uint8_t len, char* out, size_t outSize) {
  if (!out || outSize == 0) return;
  size_t pos = 0;
  for (uint8_t i = 0; i < len && (pos + 3) < outSize; i++) {
    pos += snprintf(out + pos, outSize - pos, "%02X ", data[i]);
  }
  if (pos > 0 && out[pos - 1] == ' ') out[pos - 1] = '\0';
  else out[pos] = '\0';
}

void trackRaiseCmd(bool isTx, uint8_t cmd, bool unhandled, const uint8_t* frame, uint8_t len) {
  int freeIdx = -1;
  for (int i = 0; i < RAISE_CMD_SLOTS; i++) {
    if (raiseCmdTable[i].used && raiseCmdTable[i].isTx == isTx && raiseCmdTable[i].cmd == cmd) {
      raiseCmdTable[i].count++;
      raiseCmdTable[i].lastMs = millis();
      if (!isTx) raiseCmdTable[i].unhandled = unhandled;
      formatHexStr(frame, min((int)len, 18), raiseCmdTable[i].lastHex, sizeof(raiseCmdTable[i].lastHex));
      return;
    }
    if (!raiseCmdTable[i].used && freeIdx < 0) freeIdx = i;
  }
  if (freeIdx >= 0) {
    raiseCmdTable[freeIdx].used = true;
    raiseCmdTable[freeIdx].isTx = isTx;
    raiseCmdTable[freeIdx].unhandled = unhandled;
    raiseCmdTable[freeIdx].cmd = cmd;
    raiseCmdTable[freeIdx].count = 1;
    raiseCmdTable[freeIdx].lastMs = millis();
    formatHexStr(frame, min((int)len, 18), raiseCmdTable[freeIdx].lastHex, sizeof(raiseCmdTable[freeIdx].lastHex));
  }
}

// --- Кольцевой CAN-сниффер с фильтром по ID (выделяется в памяти только при включении) ---
#define CAN_SNIFF_MAX 1500
struct __attribute__((packed)) CanSniffFrame {
  uint32_t tsMs;
  uint32_t id;
  uint8_t  dlc;
  uint8_t  dir; // 0=RX, 1=TX
  uint8_t  data[8];
};

struct CanSnifferState {
  bool enabled = false;
  uint8_t filterMode = 1; // 0=Все кадры, 1=Только диагностика и ГУ (1CDA/18DB/18EC/18EB/SA=4C/17), 2=Пользовательский фильтр ID
  uint32_t customIds[8] = {0};
  uint8_t customIdCount = 0;
  char filterStr[80] = "1CDA4CFA,1CDAFA4C,18DBFFFA";
  CanSniffFrame* buf = nullptr;
  uint16_t head = 0;
  uint16_t count = 0;
  uint32_t dropped = 0;
  uint32_t startMs = 0;
} canSniff;

void parseCustomCanFilter(const char* str) {
  strncpy(canSniff.filterStr, str, sizeof(canSniff.filterStr) - 1);
  canSniff.filterStr[sizeof(canSniff.filterStr) - 1] = '\0';
  canSniff.customIdCount = 0;
  char tmp[80];
  strncpy(tmp, str, sizeof(tmp) - 1);
  tmp[sizeof(tmp) - 1] = '\0';
  char* tok = strtok(tmp, ",; ");
  while (tok != nullptr && canSniff.customIdCount < 8) {
    uint32_t val = (uint32_t)strtoul(tok, nullptr, 16);
    if (val > 0) canSniff.customIds[canSniff.customIdCount++] = val & CAN_EFF_MASK;
    tok = strtok(nullptr, ",; ");
  }
}

bool matchCanSniffFilter(uint32_t id) {
  if (canSniff.filterMode == 0) return true;
  if (canSniff.filterMode == 1) {
    uint8_t pf = (id >> 16) & 0xFF;
    uint8_t da = (id >> 8) & 0xFF;
    uint8_t sa = id & 0xFF;
    if (pf == 0xDA || pf == 0xDB || pf == 0xEC || pf == 0xEB || pf == 0xEA) return true;
    if (sa == 0x4C || da == 0x4C || sa == 0xFA) return true;
    return false;
  }
  for (uint8_t i = 0; i < canSniff.customIdCount; i++) {
    if (canSniff.customIds[i] == id) return true;
  }
  return false;
}

void logCanSniff(uint8_t dir, uint32_t id, const uint8_t* data, uint8_t dlc) {
  if (!canSniff.enabled || !canSniff.buf) return;
  id &= CAN_EFF_MASK;
  if (!matchCanSniffFilter(id)) return;

  CanSniffFrame& slot = canSniff.buf[canSniff.head];
  slot.tsMs = millis() - canSniff.startMs;
  slot.id = id;
  slot.dlc = dlc;
  slot.dir = dir;
  memset(slot.data, 0xFF, 8);
  if (data && dlc > 0) memcpy(slot.data, data, min((int)dlc, 8));

  canSniff.head = (canSniff.head + 1) % CAN_SNIFF_MAX;
  if (canSniff.count < CAN_SNIFF_MAX) canSniff.count++;
  else canSniff.dropped++;
}

// --- Счетчики диагностики EOBD и UDS ---
struct DiagStats {
  uint32_t eobdRxCount = 0;
  uint32_t eobdTxCount = 0;
  uint8_t  lastEobdPid = 0;
  uint32_t udsRxCount  = 0;
  char     lastUdsReqHex[48] = "нет запросов";
} diagStats;

struct RaiseState {
  uint32_t rxFrames = 0;
  uint32_t checksumErrors = 0;
  uint32_t malformedFrames = 0;
  uint32_t unhandledFrames = 0;
  uint8_t lastCmd = 0;
  uint8_t lastLen = 0;
  char lastFrameHex[96] = "нет данных";
  unsigned long lastRxTime = 0;
  bool linkActive = false;
  bool sourceValid = false;
  uint8_t sourceCode = 0xFF;
  uint8_t mediaType = 0xFF;
  bool bandValid = false;
  uint8_t band = 0xFF;
  uint16_t frequency = 0;
  uint8_t volumeRaw = 0;
  uint32_t txFrames = 0;
  uint32_t requests = 0;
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
  unsigned long lastBasicStatusTxTime = 0;
  uint8_t lastBasicStatus = 0xFF;
} raiseVehicle;

unsigned long lastIgnActiveTime = 0;
unsigned long lastUsbTxTime = 0;
unsigned long lastUsbRxTime = 0;
uint32_t usbCmdRxCount = 0;
char usbRxBuf[256];
uint8_t usbRxIdx = 0;
// ============================================================================
// USB Serial (TXT: / TLM: / JSON) & Active Raise Protocol Master
// ============================================================================

void processUsbCommand(const char *line) {
  usbCmdRxCount++;
  lastUsbRxTime = millis();

  if (strncmp(line, "TXT:", 4) == 0) {
    usbInsp.txtRxCount++;
    strncpy(usbInsp.lastRawTxt, line, sizeof(usbInsp.lastRawTxt) - 1);
    usbInsp.lastRawTxt[sizeof(usbInsp.lastRawTxt) - 1] = '\0';

    const char *payload = line + 4;
    const char *p1 = strchr(payload, '|');
    if (!p1) { usbInsp.badFormatCount++; return; }
    const char *p2 = strchr(p1 + 1, '|');
    if (!p2) { usbInsp.badFormatCount++; return; }

    const char *tStart = p2 + 1;
    const char *p3 = strchr(tStart, '|');
    size_t tLen = p3 ? (size_t)(p3 - tStart) : strlen(tStart);
    if (tLen > 0) {
      char tmp[64];
      size_t cLen = min(tLen, sizeof(tmp) - 1);
      memcpy(tmp, tStart, cLen);
      tmp[cLen] = '\0';
      aus4UpdateTrackMeta(tmp, true);
    } else {
      // Пустой TXT: сбрасываем приоритет USB, чтобы заработал Raise или заглушка
      aus4LastUsbTxtMs = 0;
    }
    return;
  }

  if (strncmp(line, "TLM:", 4) == 0) {
    usbInsp.tlmRxCount++;
    strncpy(usbInsp.lastRawTlm, line, sizeof(usbInsp.lastRawTlm) - 1);
    usbInsp.lastRawTlm[sizeof(usbInsp.lastRawTlm) - 1] = '\0';

    const char* p = line + 4;
    bool gotAny = false;
    while (p && *p) {
      const char* eq = strchr(p, '=');
      if (!eq) break;
      const char* semi = strchr(eq, ';');
      int keyLen = min((int)(eq - p), 9);
      char keyBuf[10];
      strncpy(keyBuf, p, keyLen);
      keyBuf[keyLen] = '\0';

      int valLen = semi ? (int)(semi - eq - 1) : (int)strlen(eq + 1);
      valLen = constrain(valLen, 0, 31);
      char valBuf[32];
      strncpy(valBuf, eq + 1, valLen);
      valBuf[valLen] = '\0';
      float fval = atof(valBuf);

      if (keyLen > 0) { tlmSetField(keyBuf, fval); gotAny = true; }
      if (strcmp(keyBuf, "spd") == 0) { tlmOv.spd = fval; tlmOv.hasSpd = true; }
      else if (strcmp(keyBuf, "rpm") == 0 || strcmp(keyBuf, "rev") == 0) { tlmOv.rpm = fval; tlmOv.hasRpm = true; }
      else if (strcmp(keyBuf, "temp") == 0) { tlmOv.temp = fval; tlmOv.hasTemp = true; }
      else if (strcmp(keyBuf, "odo") == 0) { tlmOv.odo = fval; tlmOv.hasOdo = true; }
      else if (strcmp(keyBuf, "fuel") == 0) { tlmOv.fuel = fval; tlmOv.hasFuel = true; }
      else if (strcmp(keyBuf, "volt") == 0) { tlmOv.volt = fval; tlmOv.hasVolt = true; }
      else if (strcmp(keyBuf, "door") == 0) { tlmOv.doorMask = (uint8_t)fval; tlmOv.hasDoor = true; }
      p = semi ? semi + 1 : nullptr;
    }
    if (gotAny) { tlmOv.valid = true; tlmOv.lastUpdate = millis(); }
    else { usbInsp.badFormatCount++; }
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
      usbInsp.badFormatCount++;
    }
  }

  if (now - lastUsbTxTime >= USB_TX_INTERVAL_MS) {
    lastUsbTxTime = now;
    bool fresh = tlmFresh();
    bool engActive = truck.engine_running || cfg.test_engine_on;

    // Приоритет: CAN -> TLM -> Заглушка
    float spdF  = cfg.speed_override ? (float)cfg.test_speed_kmh :
                  (truck.speed_can_valid ? (float)truck.speed_kmh : ((fresh && tlmOv.hasSpd) ? tlmOv.spd : 0.0f));
    float rpmF  = (fresh && tlmOv.hasRpm) ? tlmOv.rpm : (engActive ? 650.0f : 0.0f);
    float tempF = truck.temp_can_valid ? truck.ambient_temp_c : ((fresh && tlmOv.hasTemp) ? tlmOv.temp : 20.0f);
    float odoF  = truck.odo_can_valid ? (truck.total_distance_m / 1000.0f) : ((fresh && tlmOv.hasOdo) ? tlmOv.odo : 0.0f);

    if (!fresh) tlmFieldCount = 0;
    // Сохраняем сложившийся JSON-формат + добавляем "night" для управления ночной темой в приложении
    Serial.printf("{\"ign\":%d,\"eng\":%d,\"spd\":%.1f,\"cc\":%d,\"rpm\":%.1f,"
                  "\"temp\":%.1f,\"baro\":%.1f,"
                  "\"ax0\":%d,\"ax1\":%d,\"ax2\":%d,\"odo\":%.1f,\"trip\":%lu,"
                  "\"ill_pct\":%d,\"night\":%d,\"acc\":%d,\"ill\":%d,\"rev\":%d,\"brk\":%d,"
                  "\"lmask\":%d,\"ped_b\":%d,\"ped_c\":%d",
                  truck.ign_on ? 1 : 0, engActive ? 1 : 0, spdF,
                  truck.cruise_set_kmh, rpmF, tempF, truck.baro_kpa,
                  truck.axle_weight_kg[0], truck.axle_weight_kg[1], truck.axle_weight_kg[2],
                  odoF, (unsigned long)(truck.trip_distance_m / 100UL),
                  truck.ill_percent, truck.night_mode ? 1 : 0,
                  acc_active ? 1 : 0, ill_active ? 1 : 0,
                  rev_active ? 1 : 0, truck.park_brake ? 1 : 0,
                  truck.lights_mask, truck.brake_pedal ? 1 : 0, truck.clutch_pedal ? 1 : 0);
    if (fresh) {
      for (int i = 0; i < tlmFieldCount; i++) {
        const char* n = tlmFields[i].name;
        if (strcmp(n, "spd") == 0 || strcmp(n, "rpm") == 0 || strcmp(n, "temp") == 0 || strcmp(n, "odo") == 0) continue;
        Serial.printf(",\"tlm_%s\":%.2f", n, tlmFields[i].value);
      }
    }
    Serial.println("}");
  }
}

uint8_t calcRaiseChecksum(const uint8_t *buf, uint8_t lenWithCmdAndLen) {
  uint8_t sum = 0;
  for (uint8_t i = 0; i < lenWithCmdAndLen; i++) sum += buf[i];
  return (uint8_t)(sum ^ 0xFF);
}

void sendRaisePacket(uint8_t cmd, const uint8_t *payload, uint8_t payloadLen) {
  uint8_t frame[36];
  if (payloadLen > 30) return;
  frame[0] = 0x2E; frame[1] = cmd; frame[2] = payloadLen;
  for (uint8_t i = 0; i < payloadLen; i++) frame[3 + i] = payload[i];
  frame[3 + payloadLen] = calcRaiseChecksum(&frame[1], payloadLen + 2);
  const uint8_t frameLen = payloadLen + 4;
  Serial2.write(frame, frameLen);

  raiseState.txFrames++;
  raiseState.lastTxCmd = cmd;
  formatHexStr(frame, min((int)frameLen, 20), raiseState.lastTxHex, sizeof(raiseState.lastTxHex));
  trackRaiseCmd(true, cmd, false, frame, frameLen);
}

void sendRaiseAck(uint8_t value) {
  Serial2.write(&value, 1);
}

// --- Принудительная отправка телеметрии в магнитолу (CAN -> TLM -> Заглушка) ---
void sendRaiseVehicleInfo() {
  const unsigned long now = millis();
  bool fresh = tlmFresh();
  bool engActive = truck.engine_running || cfg.test_engine_on;

  // 1. Обороты (TLM -> Заглушка 650 rpm при работающем двигателе)
  uint16_t rpm = (fresh && tlmOv.hasRpm) ? (uint16_t)constrain((int)tlmOv.rpm, 0, 8000) : (engActive ? 650 : 0);
  // 2. Скорость (Override -> CAN -> TLM -> 0)
  uint16_t speedCenti = cfg.speed_override ? (uint16_t)cfg.test_speed_kmh * 100U :
                        ((raiseVehicle.speedValid && (now - raiseVehicle.speedCanTime) <= 1500UL) ? raiseVehicle.speedCentiKmh :
                        ((fresh && tlmOv.hasSpd) ? (uint16_t)constrain((int)(tlmOv.spd * 100.0f), 0, 25000) : 0));
  // 3. Напряжение бортсети (TLM -> Заглушка 28.2V при заведенном / 24.4V при заглушенном)
  uint16_t voltageCenti = (fresh && tlmOv.hasVolt && tlmOv.volt > 0.0f) ? (uint16_t)constrain((int)(tlmOv.volt * 100.0f), 0, 65000) : (engActive ? 2820 : 2440);
  // 4. Температура (CAN -> TLM -> Заглушка 20.0C)
  int16_t tempDeci = (raiseVehicle.ambientTempValid && (now - raiseVehicle.ambientTempCanTime) <= 5000UL) ? raiseVehicle.ambientTempDeciC :
                     ((fresh && tlmOv.hasTemp) ? (int16_t)lroundf(tlmOv.temp * 10.0f) : 200);
  // 5. Одометр (CAN -> TLM -> 0)
  uint32_t odoKm = raiseVehicle.odometerValid ? min(raiseVehicle.odometerKm, 0xFFFFFFUL) :
                   ((fresh && tlmOv.hasOdo) ? (uint32_t)constrain((long)tlmOv.odo, 0L, 0xFFFFFFL) : 0);
  // 6. Уровень топлива (TLM -> Заглушка 50 л)
  uint8_t fuelLevel = (fresh && tlmOv.hasFuel && tlmOv.fuel >= 0.0f) ? (uint8_t)constrain((int)tlmOv.fuel, 0, 255) : 50;

  const uint8_t payload[13] = {
    0x02, (uint8_t)(rpm >> 8), (uint8_t)rpm,
    (uint8_t)(speedCenti >> 8), (uint8_t)speedCenti,
    (uint8_t)(voltageCenti >> 8), (uint8_t)voltageCenti,
    (uint8_t)((uint16_t)tempDeci >> 8), (uint8_t)((uint16_t)tempDeci),
    (uint8_t)(odoKm >> 16), (uint8_t)(odoKm >> 8), (uint8_t)odoKm, fuelLevel
  };
  sendRaisePacket(0x41, payload, sizeof(payload));
  raiseVehicle.vehicleInfoTxCount++;
  raiseVehicle.lastVehicleInfoTxTime = now;
}

void sendRaiseBasicStatus() {
  uint8_t status = 0;
  if (raiseVehicle.reverse || cfg.force_rev) status |= 0x01;
  if (raiseVehicle.parkBrake)                status |= 0x02;
  if (raiseVehicle.nearLights)               status |= 0x04;
  if ((truck.lights_mask & 8) != 0)          status |= 0x08;
  if (truck.brake_pedal)                     status |= 0x10;
  if (truck.clutch_pedal)                    status |= 0x20;
  const uint8_t payload[1] = { status };
  sendRaisePacket(0x24, payload, 1);
  raiseVehicle.lastBasicStatus = status;
  raiseVehicle.lastBasicStatusTxTime = millis();
}

void serviceRaiseVehicleTelemetry(unsigned long now) {
  static unsigned long lastVinTx = 0;
  if ((now - raiseVehicle.lastVehicleInfoTxTime) >= 250UL) {
    sendRaiseVehicleInfo();
    int16_t stVal = constrain(truck.steer_deg * 10, -5400, 5400);
    const uint8_t st[2] = { (uint8_t)(stVal & 0xFF), (uint8_t)((stVal >> 8) & 0xFF) };
    sendRaisePacket(0x29, st, 2);

    if (cfg.push_door_raise) {
      const uint8_t dp[2] = { 0x01, (tlmFresh() && tlmOv.hasDoor) ? tlmOv.doorMask : (uint8_t)0x00 };
      sendRaisePacket(0x41, dp, 2);
    }
    if (cfg.push_ac_raise) {
      const uint8_t ac[5] = { 0x00, 0x00, 0x00, 0x00, 0x00 };
      sendRaisePacket(0x21, ac, 5);
    }
    uint8_t illLvl = ((truck.ign_on && truck.ill_on) || cfg.force_ill) ? 0xFF : 0x00;
    sendRaisePacket(0x14, &illLvl, 1);
  }
  if (aus4VinCaptured && (now - lastVinTx) >= 5000UL) {
lastVinTx = now;
sendRaisePacket(0x53, (const uint8_t*)aus4Vin, 17);
}
if ((now - raiseVehicle.lastBasicStatusTxTime) >= 100UL) sendRaiseBasicStatus();
}
void processRaisePacket(const uint8_t *frame, uint8_t frameLen) {
  const uint8_t cmd = frame[1];
  const uint8_t len = frame[2];
  const uint8_t *data = &frame[3];
  bool isUnhandled = false;

  raiseState.rxFrames++;
  raiseState.lastCmd = cmd;
  raiseState.lastLen = len;
  raiseState.lastRxTime = millis();
  raiseState.linkActive = true;
  formatHexStr(frame, min((int)frameLen, 20), raiseState.lastFrameHex, sizeof(raiseState.lastFrameHex));

  switch (cmd) {
    case 0x90:
      if (len >= 1) {
        raiseState.requests++;
        if (data[0] == 0x41 && len >= 2 && data[1] == 0x02) sendRaiseVehicleInfo();
        else if (data[0] == 0x24) sendRaiseBasicStatus();
      }
      break;
    case 0xC0:
      if (len >= 1) {
        raiseState.sourceValid = true;
        raiseState.sourceCode = data[0];
        raiseState.mediaType = (len >= 2) ? data[1] : 0;
        if (data[0] == 0x01 || data[0] == 0x0A) {
          aus4SourceCode = 0x01;
        } else if (data[0] == 0x05 || data[0] == 0x0B) {
          aus4SourceCode = 0x30;
          strcpy(aus4ShortStatus, "BT AUDIO");
        } else if (data[0] == 0x07) {
          aus4SourceCode = 0x50;
          strcpy(aus4ShortStatus, "AUX     ");
        } else {
          aus4SourceCode = 0x20;
          strcpy(aus4ShortStatus, "SD-CARD1");
        }
        if (len >= 6) aus4TrackTimeSec = uint16_t(data[4]) * 60 + data[5];
        aus4NotifyMediaChanged();
      }
      break;
    case 0xC2:
      if (len >= 4) {
        const bool knownBand = (data[0] <= 0x03) || (data[0] >= 0x10 && data[0] <= 0x13);
        if (knownBand) {
          raiseState.band = data[0];
          raiseState.bandValid = true;
          raiseState.frequency = (uint16_t)data[1] | ((uint16_t)data[2] << 8);
          aus4SourceCode = (data[0] <= 0x03) ? 0x01 : 0x08;
          if (data[0] <= 0x03) {
            snprintf(aus4ShortStatus, sizeof(aus4ShortStatus), "FM %.1f", raiseState.frequency / 100.0f);
            snprintf(aus4FreqStr, sizeof(aus4FreqStr), "FM %.1f MHz", raiseState.frequency / 100.0f);
          } else {
            snprintf(aus4ShortStatus, sizeof(aus4ShortStatus), "AM %u", raiseState.frequency);
            snprintf(aus4FreqStr, sizeof(aus4FreqStr), "AM %u kHz", raiseState.frequency);
          }
          aus4NotifyMediaChanged();
        }
      }
      break;
    case 0xC3:
    case 0x70:
    case 0x71:
      if (len >= 2) {
        char tmp[64];
        uint8_t copyLen = min((int)len - 1, (int)sizeof(tmp) - 1);
        memcpy(tmp, &data[1], copyLen);
        tmp[copyLen] = '\0';
        aus4UpdateTrackMeta(tmp, false);
      }
      break;
    case 0xC4:
      if (len >= 1) {
        raiseState.volumeRaw = (uint8_t)(data[0] & 0x7F);
        bool muted = ((data[0] & 0x80) != 0);
        aus4SetVolumeFromRaise(raiseState.volumeRaw, 30, muted);
      }
      break;
    case 0xC5:
      if (len >= 1) {
        aus4PhoneActive = (data[0] != 0);
        if (aus4PhoneActive && len >= 2) {
          uint8_t pLen = min((int)len - 1, (int)sizeof(aus4PhoneText) - 1);
          memcpy(aus4PhoneText, &data[1], pLen);
          aus4PhoneText[pLen] = '\0';
        } else {
          aus4PhoneText[0] = '\0';
        }
      }
      break;
    case 0xA0:
      // Настройки DSP/усилителя магнитолы (игнорируем, чтобы не числилась в неизвестных)
      break;
    case 0xA7:
      // Системная дата/время от Android: [YY, MM, DD, HH, MM, SS]
      if (len >= 6) {
        // При необходимости эти данные можно использовать для синхронизации часов J1939 (PGN 0xFEE6)
      }
      break;  
    case 0x30:
      break;
    default:
      raiseState.unhandledFrames++;
      isUnhandled = true;
      break;
  }
  trackRaiseCmd(false, cmd, isUnhandled, frame, frameLen);
}

void handleRadioUart() {
  static uint8_t rxBuf[160];
  static uint8_t rxIdx = 0;
  static uint8_t packetLen = 0;
  static unsigned long lastByteTime = 0;

  unsigned long now = millis();
  if (rxIdx > 0 && (now - lastByteTime) > 25) {
    rxIdx = 0; packetLen = 0; raiseState.malformedFrames++;
  }
  while (Serial2.available()) {
    uint8_t b = (uint8_t)Serial2.read();
    lastByteTime = millis();
    if (rxIdx == 0) {
      if (b != 0x2E) continue;
      rxBuf[0] = b; rxIdx = 1; packetLen = 0; continue;
    }
    if (rxIdx >= sizeof(rxBuf)) {
      rxIdx = 0; packetLen = 0; raiseState.malformedFrames++; continue;
    }
    rxBuf[rxIdx++] = b;
    if (rxIdx == 3) {
      packetLen = (uint8_t)(rxBuf[2] + 4);
      if (packetLen < 4 || packetLen > sizeof(rxBuf)) { rxIdx = 0; packetLen = 0; }
      continue;
    }
    if (packetLen > 0 && rxIdx >= packetLen) {
      uint8_t expected = calcRaiseChecksum(&rxBuf[1], (uint8_t)(packetLen - 2));
      if (rxBuf[packetLen - 1] == expected) {
        sendRaiseAck(0xFF);
        processRaisePacket(rxBuf, packetLen);
      } else {
        raiseState.checksumErrors++;
        sendRaiseAck(0xF0);
      }
      rxIdx = 0; packetLen = 0;
    }
  }
}
// ============================================================================
// CAN Bus Parser, EOBD (TWAI) Emulator & HEX Helper
// ============================================================================

void parseScaniaCAN(const struct can_frame &frame) {
  truck.can_rx_count++;
  uint32_t id = frame.can_id & CAN_EFF_MASK;

  // Запись в кольцевой сниффер (если включен пользователем в веб-морде)
  if (canSniff.enabled) {
    logCanSniff(0, id, frame.data, frame.can_dlc);
  }

  // Фиксируем входящие UDS-запросы диагностики (от SDP3)
  if (((id >> 8) & 0xFFFF) == 0xDA4C || id == 0x18DBFFFA) {
    diagStats.udsRxCount++;
    formatHexStr(frame.data, frame.can_dlc, diagStats.lastUdsReqHex, sizeof(diagStats.lastUdsReqHex));
  }

  switch (id) {
    case 0x0CFF3127:
      if (frame.can_dlc >= 4) {
        if (frame.data[2] == 0x00 && frame.data[3] == 0xC0) { truck.ign_on = true; lastIgnActiveTime = millis(); }
        else if (frame.data[2] == 0xFF) truck.ign_on = false;
      }
      break;
    case 0x0CFF6327:
      if (frame.can_dlc >= 3) {
        uint8_t b0 = frame.data[0];
        truck.acc_radio_mode = (b0 == 0x3D || b0 == 0x3C || b0 == 0x30 || b0 == 0x34);
        truck.engine_running = (b0 == 0x34);
        if (truck.acc_radio_mode || truck.engine_running) lastIgnActiveTime = millis();
      }
      break;
    case 0x18D0FF17:
      if (frame.can_dlc >= 1 && frame.data[0] <= 250) {
        truck.ill_percent = (uint8_t)constrain((int)round(frame.data[0] * 100.0f / 250.0f), 2, 100);
      }
      break;
    case 0x18FFD517:
      if (frame.can_dlc >= 2 && frame.data[1] < 0xFE) {
        truck.night_mode = ((frame.data[1] & 0x40) != 0);
      }
      break;
    case 0x14F0090B:
      if (frame.can_dlc >= 2) {
        uint16_t rawSt = ((uint16_t)frame.data[1] << 8) | frame.data[0];
        if (rawSt < 0xFA00) truck.steer_deg = (int16_t)round(((rawSt * 0.0009765625f) - 31.374f) * 57.2958f);
      }
      break;
    case 0x18FFB11E:
      if (frame.can_dlc >= 8) {
        uint8_t rev_bits = (frame.data[1] >> 4) & 0x03;
        truck.rev_on = (rev_bits == 0x01);
        raiseVehicle.reverseValid = (rev_bits <= 1);
        raiseVehicle.reverse = (rev_bits == 1);
        raiseVehicle.reverseCanTime = millis();

        bool pos_on = ((frame.data[6] & 0x10) != 0);
        bool drl_on = ((frame.data[4] & 0x05) != 0);
        bool dip_on = (((frame.data[0] >> 2) & 0x03) == 0x01);
        bool main_on = ((frame.data[0] & 0x03) == 0x01);
        truck.ill_on = (pos_on && !drl_on) || dip_on || main_on;
        raiseVehicle.nearLightsValid = (((frame.data[0] >> 2) & 0x03) <= 1);
        raiseVehicle.nearLights = dip_on;
        raiseVehicle.nearLightsCanTime = millis();

        uint8_t mask = 0;
        if (drl_on) mask |= 1;
        if (pos_on) mask |= 2;
        if (dip_on) mask |= 4;
        if (main_on) mask |= 8;
        if (truck.rev_on) mask |= 16;
        truck.lights_mask = mask;
      }
      break;
    case 0x18FEF127:
      if (frame.can_dlc >= 6) {
        uint16_t raw_speed = ((uint16_t)frame.data[2] << 8) | frame.data[1];
        if (raw_speed < 0xFA00) {
          truck.speed_kmh = (uint8_t)((raw_speed / 256.0f) + 0.5f);
          truck.speed_can_valid = true;
          raiseVehicle.speedCentiKmh = (uint16_t)(((uint32_t)raw_speed * 100U + 128U) / 256U);
          raiseVehicle.speedValid = true;
          raiseVehicle.speedCanTime = millis();
        }
        uint8_t park_bits = (frame.data[0] >> 2) & 0x03;
        raiseVehicle.parkBrakeValid = (park_bits <= 1);
        raiseVehicle.parkBrake = (park_bits == 0x01);
        raiseVehicle.parkBrakeCanTime = millis();
        truck.park_brake = (park_bits == 0x01);
        truck.brake_pedal = (((frame.data[3] >> 4) & 0x03) == 0x01);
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
          truck.temp_can_valid = true;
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
        uint32_t tot = ((uint32_t)frame.data[3] << 24) | ((uint32_t)frame.data[2] << 16) | ((uint32_t)frame.data[1] << 8) | (uint32_t)frame.data[0];
        uint32_t trp = ((uint32_t)frame.data[7] << 24) | ((uint32_t)frame.data[6] << 16) | ((uint32_t)frame.data[5] << 8) | (uint32_t)frame.data[4];
        if (tot < 0xFA000000UL) {
          truck.total_distance_m = tot * 5UL;
          truck.odo_can_valid = true;
          raiseVehicle.odometerKm = truck.total_distance_m / 1000UL;
          raiseVehicle.odometerValid = true;
        }
        if (trp < 0xFA000000UL) truck.trip_distance_m = trp * 5UL;
      }
      break;
  }
  aus4HandleClusterSync(mcp2515, frame);
  aus4CaptureVinFrame(frame);
  aus4HandleUdsFrame(mcp2515, frame);
}

void handleEOBD() {
  bool fresh = tlmFresh();
  bool activeEngine = cfg.speed_override ? cfg.test_engine_on : truck.engine_running;
  uint8_t activeSpeed = cfg.speed_override ? cfg.test_speed_kmh :
                        (truck.speed_can_valid ? truck.speed_kmh :
                        ((fresh && tlmOv.hasSpd) ? (uint8_t)constrain((int)tlmOv.spd, 0, 250) : 0));

  twai_message_t rx_msg;
  while (twai_receive(&rx_msg, 0) == ESP_OK) {
    diagStats.eobdRxCount++;
    if (!rx_msg.extd && (rx_msg.identifier == 0x7DF || rx_msg.identifier == 0x7E0) && rx_msg.data_length_code >= 3 && rx_msg.data[1] == 0x01) {
      uint8_t pid = rx_msg.data[2];
      diagStats.lastEobdPid = pid;
      twai_message_t tx_msg = {};
      tx_msg.identifier = 0x7E8; tx_msg.data_length_code = 8;
      memset(tx_msg.data, 0x00, 8);
      bool sendResp = true;

      if (pid == 0x00) {
        tx_msg.data[0] = 0x06; tx_msg.data[1] = 0x41; tx_msg.data[2] = 0x00;
        tx_msg.data[3] = 0x08; tx_msg.data[4] = 0x18; tx_msg.data[5] = 0x00; tx_msg.data[6] = 0x01;
      } else if (pid == 0x20) {
        tx_msg.data[0] = 0x06; tx_msg.data[1] = 0x41; tx_msg.data[2] = 0x20;
        tx_msg.data[3] = 0x00; tx_msg.data[4] = 0x00; tx_msg.data[5] = 0x00; tx_msg.data[6] = 0x01;
      } else if (pid == 0x40) {
        tx_msg.data[0] = 0x06; tx_msg.data[1] = 0x41; tx_msg.data[2] = 0x40;
        tx_msg.data[3] = 0x40; tx_msg.data[4] = 0x00; tx_msg.data[5] = 0x00; tx_msg.data[6] = 0x00;
      } else if (pid == 0x0D) {
        tx_msg.data[0] = 0x03; tx_msg.data[1] = 0x41; tx_msg.data[2] = 0x0D;
        tx_msg.data[3] = activeSpeed;
      } else if (pid == 0x0C) {
        uint16_t rpm_val = cfg.speed_override ? (cfg.test_engine_on ? 2600 : 0) :
                           ((fresh && tlmOv.hasRpm) ? (uint16_t)(constrain((int)tlmOv.rpm, 0, 8000) * 4) :
                           (activeEngine ? 2600 : 0));
        tx_msg.data[0] = 0x04; tx_msg.data[1] = 0x41; tx_msg.data[2] = 0x0C;
        tx_msg.data[3] = rpm_val >> 8; tx_msg.data[4] = rpm_val & 0xFF;
      } else if (pid == 0x05) {
        tx_msg.data[0] = 0x03; tx_msg.data[1] = 0x41; tx_msg.data[2] = 0x05;
        tx_msg.data[3] = (!cfg.speed_override && fresh && tlmOv.hasTemp) ? (uint8_t)constrain((int)tlmOv.temp + 40, 0, 255) :
                         (activeEngine ? 125 : ((int8_t)truck.ambient_temp_c + 40));
      } else if (pid == 0x42) {
        uint16_t v = activeEngine ? 28200 : 24400;
        tx_msg.data[0] = 0x04; tx_msg.data[1] = 0x41; tx_msg.data[2] = 0x42;
        tx_msg.data[3] = v >> 8; tx_msg.data[4] = v & 0xFF;
      } else {
        sendResp = false;
      }

      if (sendResp && twai_transmit(&tx_msg, pdMS_TO_TICKS(5)) == ESP_OK) {
        diagStats.eobdTxCount++;
      }
    }
  }
}

uint8_t parseHexBytes(const String& hexStr, uint8_t* out, uint8_t maxLen) {
  uint8_t count = 0;
  char clean[128];
  size_t cIdx = 0;
  for (size_t i = 0; i < hexStr.length() && cIdx < sizeof(clean) - 1; i++) {
    char c = hexStr[i];
    if ((c >= '0' && c <= '9') || (c >= 'A' && c <= 'F') || (c >= 'a' && c <= 'f')) {
      clean[cIdx++] = c;
    }
  }
  clean[cIdx] = '\0';
  for (size_t i = 0; i + 1 < cIdx && count < maxLen; i += 2) {
    char b[3] = { clean[i], clean[i + 1], 0 };
    out[count++] = (uint8_t)strtol(b, nullptr, 16);
  }
  return count;
}

// ============================================================================
// Modular Web UI, Setup & Main Loop (Strict Power Saving when ACC = OFF)
// ============================================================================

void appendJsonEscaped(String& dst, const char* src) {
  for (size_t i = 0; src[i] != '\0'; i++) {
    char c = src[i];
    if (c == 0x22 || c == 0x5C) dst += (char)0x5C; // экранируем " и \ по ASCII-кодам
    dst += c;
  }
}

void setupWebApi() {
    server.on("/api/status", HTTP_GET, []() {
    server.setContentLength(CONTENT_LENGTH_UNKNOWN);
    server.send(200, "application/json", "");

    char hdr[1100];
    snprintf(hdr, sizeof(hdr),
      "{\"ign\":%d,\"eng\":%d,\"spd\":%d,\"night\":%d,\"p_acc\":%d,\"p_ill\":%d,\"p_rev\":%d,"
      "\"f_ill\":%d,\"f_rev\":%d,\"spd_ov\":%d,\"t_spd\":%d,\"t_eng\":%d,\"p_ac\":%d,\"p_door\":%d,"
      "\"e_rx\":%lu,\"e_tx\":%lu,\"e_pid\":%u,\"c_rx\":%lu,\"u_rx\":%lu,\"u_last\":\"%s\","
      "\"r_rx\":%lu,\"r_tx\":%lu,\"r_err\":%lu,\"r_unh\":%lu,"
      "\"sn_en\":%d,\"sn_cnt\":%u,\"sn_drp\":%lu,\"sn_fm\":%u,\"sn_fs\":\"%s\","
      "\"usb_txt_c\":%lu,\"usb_tlm_c\":%lu,\"usb_bad\":%lu,"
      "\"src\":%u,\"vol\":%u,\"trk\":%u,\"tm\":%u,\"title\":\"%s\",\"artist\":\"%s\",",
      truck.ign_on ? 1 : 0, (truck.engine_running || cfg.test_engine_on) ? 1 : 0, truck.speed_kmh, truck.night_mode ? 1 : 0,
      digitalRead(PIN_OUT_ACC), digitalRead(PIN_OUT_ILL), digitalRead(PIN_OUT_REV),
      cfg.force_ill ? 1 : 0, cfg.force_rev ? 1 : 0, cfg.speed_override ? 1 : 0,
      cfg.test_speed_kmh, cfg.test_engine_on ? 1 : 0, cfg.push_ac_raise ? 1 : 0, cfg.push_door_raise ? 1 : 0,
      (unsigned long)diagStats.eobdRxCount, (unsigned long)diagStats.eobdTxCount, diagStats.lastEobdPid,
      (unsigned long)truck.can_rx_count, (unsigned long)diagStats.udsRxCount, diagStats.lastUdsReqHex,
      (unsigned long)raiseState.rxFrames, (unsigned long)raiseState.txFrames,
      (unsigned long)(raiseState.checksumErrors + raiseState.malformedFrames), (unsigned long)raiseState.unhandledFrames,
      canSniff.enabled ? 1 : 0, canSniff.count, (unsigned long)canSniff.dropped, canSniff.filterMode, canSniff.filterStr,
      (unsigned long)usbInsp.txtRxCount, (unsigned long)usbInsp.tlmRxCount, (unsigned long)usbInsp.badFormatCount,
      aus4SourceCode, aus4Volume32, aus4TrackNumber, aus4TrackTimeSec, aus4Title, aus4Artist);
    server.sendContent(hdr);

    String tmp;
    tmp.reserve(256);
    tmp = "\"raw_txt\":\"";
    appendJsonEscaped(tmp, usbInsp.lastRawTxt);
    tmp += "\",\"raw_tlm\":\"";
    appendJsonEscaped(tmp, usbInsp.lastRawTlm);
    tmp += "\",\"rcmds\":[";
    server.sendContent(tmp);

    bool first = true;
    char item[160];
    for (int i = 0; i < RAISE_CMD_SLOTS; i++) {
      if (!raiseCmdTable[i].used) continue;
      snprintf(item, sizeof(item), "%s{\"dir\":\"%s\",\"cmd\":\"%02X\",\"unh\":%d,\"cnt\":%lu,\"hex\":\"%s\"}",
        first ? "" : ",",
        raiseCmdTable[i].isTx ? "TX" : "RX", raiseCmdTable[i].cmd,
        raiseCmdTable[i].unhandled ? 1 : 0, (unsigned long)raiseCmdTable[i].count,
        raiseCmdTable[i].lastHex);
      first = false;
      server.sendContent(item);
    }
    server.sendContent("]}");
    server.sendContent("");
  });

  server.on("/api/ctrl", HTTP_GET, []() {
    if (server.hasArg("f_ill"))  cfg.force_ill       = (server.arg("f_ill").toInt() == 1);
    if (server.hasArg("f_rev"))  cfg.force_rev       = (server.arg("f_rev").toInt() == 1);
    if (server.hasArg("spd_ov")) cfg.speed_override  = (server.arg("spd_ov").toInt() == 1);
    if (server.hasArg("t_spd"))  cfg.test_speed_kmh  = (uint8_t)constrain(server.arg("t_spd").toInt(), 0, 180);
    if (server.hasArg("t_eng"))  cfg.test_engine_on  = (server.arg("t_eng").toInt() == 1);
    if (server.hasArg("night"))  truck.night_mode    = (server.arg("night").toInt() == 1);
    if (server.hasArg("p_ac"))   cfg.push_ac_raise   = (server.arg("p_ac").toInt() == 1);
    if (server.hasArg("p_door")) cfg.push_door_raise = (server.arg("p_door").toInt() == 1);

    if (server.hasArg("src")) {
      aus4SourceCode = (uint8_t)server.arg("src").toInt();
      if (aus4SourceCode == 0x01) { strcpy(aus4ShortStatus, "FM 101.2"); strcpy(aus4FreqStr, "FM 101.2 MHz"); }
      else if (aus4SourceCode == 0x30) strcpy(aus4ShortStatus, "BT AUDIO");
      else if (aus4SourceCode == 0x50) strcpy(aus4ShortStatus, "AUX     ");
      else strcpy(aus4ShortStatus, "SD-CARD1");
      aus4NotifyMediaChanged();
    }
    if (server.hasArg("meta")) aus4UpdateTrackMeta(server.arg("meta").c_str(), true);

    if (server.hasArg("clr_raise")) {
      for (int i = 0; i < RAISE_CMD_SLOTS; i++) raiseCmdTable[i].used = false;
      raiseState.rxFrames = 0; raiseState.txFrames = 0; raiseState.unhandledFrames = 0;
    }
    server.send(200, "text/plain", "OK");
  });

  server.on("/api/send_uart", HTTP_GET, []() {
    uint8_t cmdByte = (uint8_t)strtoul(server.arg("cmd").c_str(), nullptr, 16);
    uint8_t payload[30];
    uint8_t pLen = parseHexBytes(server.arg("data"), payload, sizeof(payload));
    sendRaisePacket(cmdByte, payload, pLen);
    server.send(200, "text/plain", "OK");
  });

  server.on("/api/send_can", HTTP_GET, []() {
    uint32_t canId = (uint32_t)strtoul(server.arg("id").c_str(), nullptr, 16) & CAN_EFF_MASK;
    uint8_t data[8];
    uint8_t dlc = parseHexBytes(server.arg("data"), data, 8);
    if (canId > 0) {
      aus4SendCan(mcp2515, canId, data, dlc);
      if (canSniff.enabled) logCanSniff(1, canId, data, dlc);
    }
    server.send(200, "text/plain", "OK");
  });

  server.on("/api/sniff", HTTP_GET, []() {
    if (server.hasArg("fm")) canSniff.filterMode = (uint8_t)server.arg("fm").toInt();
    if (server.hasArg("fs")) parseCustomCanFilter(server.arg("fs").c_str());
    if (server.hasArg("en")) {
      bool wantEn = (server.arg("en").toInt() == 1);
      if (wantEn && !canSniff.enabled) {
        if (!canSniff.buf) canSniff.buf = (CanSniffFrame*)malloc(sizeof(CanSniffFrame) * CAN_SNIFF_MAX);
        if (canSniff.buf) {
          canSniff.head = 0; canSniff.count = 0; canSniff.dropped = 0;
          canSniff.startMs = millis();
          canSniff.enabled = true;
        }
      } else if (!wantEn && canSniff.enabled) {
        canSniff.enabled = false;
      }
    }
    if (server.hasArg("clr")) {
      canSniff.head = 0; canSniff.count = 0; canSniff.dropped = 0; canSniff.startMs = millis();
    }
    server.send(200, "text/plain", "OK");
  });

    // 5. Обновление прошивки ESP32 по Wi-Fi (.bin файл из Arduino IDE)
  server.on("/update", HTTP_POST, []() {
    bool ok = !Update.hasError();
    server.send(200, "text/plain; charset=utf-8", ok ? "OK! Перезагрузка ESP32..." : "Ошибка обновления!");
    otaInProgress = false;
    if (ok) {
      delay(400);
      ESP.restart();
    }
  }, []() {
    HTTPUpload& upload = server.upload();
    if (upload.status == UPLOAD_FILE_START) {
      otaInProgress = true;
      Update.begin(UPDATE_SIZE_UNKNOWN);
    } else if (upload.status == UPLOAD_FILE_WRITE) {
      Update.write(upload.buf, upload.currentSize);
    } else if (upload.status == UPLOAD_FILE_END) {
      Update.end(true);
    } else if (upload.status == UPLOAD_FILE_ABORTED) {
      Update.end();
      otaInProgress = false;
    }
  });

  server.on("/api/sniff.asc", HTTP_GET, []() {
    server.sendHeader("Content-Disposition", "attachment; filename=\"scania_can_log.asc\"");
    server.setContentLength(CONTENT_LENGTH_UNKNOWN);
    server.send(200, "text/plain", "");
    server.sendContent("date Wed Dec 30 18:00:00 2026\r\nbase hex  timestamps absolute\r\ninternal events logged\r\n");

    if (canSniff.buf && canSniff.count > 0) {
      uint16_t startIdx = (canSniff.count == CAN_SNIFF_MAX) ? canSniff.head : 0;
      char line[96];
      for (uint16_t i = 0; i < canSniff.count; i++) {
        uint16_t idx = (startIdx + i) % CAN_SNIFF_MAX;
        const CanSniffFrame& f = canSniff.buf[idx];
        float sec = f.tsMs / 1000.0f;
        snprintf(line, sizeof(line), " %9.4f 1  %08Xx       %s   d %u %02X %02X %02X %02X %02X %02X %02X %02X\r\n",
          sec, f.id, f.dir ? "Tx" : "Rx", f.dlc,
          f.data[0], f.data[1], f.data[2], f.data[3], f.data[4], f.data[5], f.data[6], f.data[7]);
        server.sendContent(line);
      }
    }
    server.sendContent("");
  });
}


void setupWebUi() {
  setupWebApi();

  server.on("/", HTTP_GET, []() {
    static const char PAGE_HTML[] PROGMEM = R"HTML(
<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Scania Bridge v10</title><style>
body{font-family:system-ui,sans-serif;background:#0d0f12;color:#e5e7eb;margin:0;padding:10px;font-size:13px}
h2{margin:0 0 10px;font-size:16px;color:#f3f4f6;display:flex;justify-content:space-between;align-items:center}
.tabs{display:flex;gap:6px;margin-bottom:10px;overflow-x:auto}
.tab{background:#1c2026;color:#9ca3af;border:1px solid #2d333d;border-radius:6px;padding:7px 11px;font-weight:600;cursor:pointer;white-space:nowrap}
.tab.active{background:#2563eb;border-color:#3b82f6;color:#fff}
.panel{display:none}.panel.active{display:block}
.card{background:#16191f;border:1px solid #262b34;border-radius:8px;padding:10px;margin-bottom:10px}
.ct{font-weight:700;font-size:12px;text-transform:uppercase;color:#9ca3af;margin-bottom:8px}
.grid{display:grid;grid-template-columns:repeat(3,1fr);gap:6px;margin-bottom:8px}
.tog{background:#222730;color:#d1d5db;border:1px solid #374151;border-radius:6px;padding:8px 4px;font-weight:600;cursor:pointer;text-align:center;font-size:12px}
.tog.on{background:#15803d;border-color:#22c55e;color:#fff}
.row{display:flex;gap:6px;flex-wrap:wrap;align-items:center;margin:6px 0}
input[type=text],input[type=number],select{background:#1f242d;color:#fff;border:1px solid #374151;border-radius:5px;padding:5px 7px;font-size:13px}
input[type=range]{flex:1}
button.btn{background:#2563eb;color:#fff;border:0;border-radius:5px;padding:6px 10px;font-weight:600;cursor:pointer;font-size:12px}
button.sec{background:#374151;color:#e5e7eb;border:0;border-radius:5px;padding:5px 9px;cursor:pointer;font-size:12px}
.box{background:#0b0d10;padding:6px 8px;border-radius:5px;font-family:monospace;font-size:11px;color:#a7f3d0;word-break:break-all;margin-top:4px}
table{width:100%;border-collapse:collapse;font-family:monospace;font-size:11px;margin-top:6px}
th,td{border-bottom:1px solid #262b34;padding:4px;text-align:left}
.unh{color:#fbbf24;font-weight:700}
</style></head><body>

<h2><span>Scania Bridge v10</span><span id="top_st" style="font-size:11px;color:#34d399">ЗАГРУЗКА...</span></h2>

<div class="tabs">
  <button class="tab active" onclick="openTab(0)">1. Raise / UART</button>
  <button class="tab" onclick="openTab(1)">2. CAN / SDP3 Лог</button>
  <button class="tab" onclick="openTab(2)">3. USB / Экран</button>
  <button class="tab" onclick="openTab(3)">4. Выходы / EOBD</button>
</div>

<div class="panel active" id="p0">
  <div class="card">
    <div class="ct">Активный обмен Raise (RX / TX)</div>
    <div class="box">RX: <span id="r_rx">0</span> | TX: <span id="r_tx">0</span> | Ошибки: <span id="r_err">0</span> | Нераспознано: <span id="r_unh" class="unh">0</span></div>
    <div class="row" style="margin-top:8px">
      <button id="b_pac" class="tog" style="padding:5px 8px" onclick="tog('p_ac')">Климат 0x21</button>
      <button id="b_pdr" class="tog" style="padding:5px 8px" onclick="tog('p_door')">Двери 0x41</button>
      <button class="sec" onclick="ctrl('clr_raise=1')">Очистить таблицу</button>
    </div>
    <table>
      <thead><tr><th>Dir</th><th>CMD</th><th>Cnt</th><th>Последний HEX пакет</th></tr></thead>
      <tbody id="r_tbl"></tbody>
    </table>
  </div>

  <div class="card">
    <div class="ct">Ручная отправка пакета в UART (Raise 0x2E)</div>
    <div class="row">
      <input type="text" id="u_cmd" placeholder="CMD (90)" style="width:90px">
      <input type="text" id="u_dat" placeholder="Payload HEX (C0 00)" style="flex:1">
      <button class="btn" onclick="sendUart()">Отправить</button>
    </div>
  </div>
</div>

<div class="panel" id="p1">
  <div class="card">
    <div class="ct">Запись лога CAN (для анализа SDP3 и шины)</div>
    <div class="row">
      <select id="sn_fm" onchange="setSniffCfg()">
        <option value="1">Фильтр: Диагностика SDP3 и ГУ (0x4C/0x17)</option>
        <option value="2">Фильтр: Свои ID (указать ниже)</option>
        <option value="0">Без фильтра: Вся шина (Raw)</option>
      </select>
    </div>
    <div class="row">
      <input type="text" id="sn_fs" placeholder="ID через запятую: 1CDA4CFA,1CDAFA4C" style="flex:1" onchange="setSniffCfg()">
    </div>
    <div class="row">
      <button id="b_sn" class="tog" style="flex:1" onclick="togSniff()">Запись лога: ВЫКЛ</button>
      <button class="sec" onclick="fetch('/api/sniff?clr=1').then(refresh)">Сброс</button>
      <a href="/api/sniff.asc" class="btn" style="text-decoration:none">Скачать .ASC</a>
    </div>
    <div class="box">Записано кадров: <span id="sn_cnt">0</span> / 1500 (Потеряно: <span id="sn_drp">0</span>)</div>
  </div>

  <div class="card">
    <div class="ct">Диагностика SDP3 (UDS) и отправка в CAN</div>
    <div class="box" style="margin-bottom:6px">CAN RX: <span id="c_rx">0</span> | UDS RX: <span id="u_rx">0</span> | Last UDS: <span id="u_last">—</span></div>
    <div class="row">
      <input type="text" id="c_id" placeholder="29-bit ID (1CDA4CFA)" style="width:130px">
      <input type="text" id="c_dat" placeholder="HEX байты (03 22 F1 90)" style="flex:1">
      <button class="btn" onclick="sendCan()">В CAN</button>
    </div>
  </div>
</div>

<div class="panel" id="p2">
  <div class="card">
    <div class="ct">Инспектор USB Serial (Android приложение)</div>
    <div class="box">TXT rx: <span id="ut_c">0</span> | TLM rx: <span id="um_c">0</span> | Ошибки: <span id="ub_c">0</span></div>
    <div class="box" style="color:#93c5fd">Last TXT: <span id="ut_raw">—</span></div>
    <div class="box" style="color:#fde68a">Last TLM: <span id="um_raw">—</span></div>
  </div>

  <div class="card">
    <div class="ct">Тест вывода на приборку (BAM / Media)</div>
    <div class="row">
      <select id="src" onchange="ctrl('src='+this.value)">
        <option value="32">SD / USB (0x20)</option>
        <option value="1">FM Radio (0x01)</option>
        <option value="48">Bluetooth (0x30)</option>
        <option value="80">AUX (0x50)</option>
      </select>
      <input type="text" id="meta" placeholder="Исполнитель - Трек" style="flex:1">
      <button class="btn" onclick="ctrl('meta='+encodeURIComponent($('meta').value))">На экран</button>
    </div>
    <div class="box">На экране: <span id="m_now">—</span> (Трек #<span id="m_trk">1</span>, <span id="m_tm">0</span>с)</div>
  </div>
</div>

<div class="panel" id="p3">
  <div class="card">
    <div class="ct">Проверка выходов ESP32 (GPIO 25/26/27)</div>
    <div class="grid">
      <div class="tog on">ACC (GPIO25)<br><span id="s_acc">ON</span></div>
      <button id="b_ill" class="tog" onclick="tog('f_ill')">ILL (GPIO26)<br><span id="s_ill">OFF</span></button>
      <button id="b_rev" class="tog" onclick="tog('f_rev')">REV (GPIO27)<br><span id="s_rev">OFF</span></button>
    </div>
    <div class="row">
      <button id="b_ngt" class="tog" style="flex:1" onclick="tog('night')">Режим НОЧЬ (CAN + USB JSON): <span id="s_ngt">ВЫКЛ</span></button>
    </div>
  </div>

  <div class="card">
    <div class="ct">Эмуляция скорости EOBD (Проектор TWAI)</div>
    <div class="grid" style="grid-template-columns:1fr 1fr">
      <button id="b_spd_ov" class="tog" onclick="tog('spd_ov')">Тест EOBD<br><span id="s_spd_ov">ВЫКЛ</span></button>
      <button id="b_t_eng" class="tog" onclick="tog('t_eng')">Двигатель (650 RPM)<br><span id="s_t_eng">СТОП</span></button>
    </div>
    <div class="row">
      <span>Скорость: <b id="v_t_spd">60</b> км/ч</span>
      <input type="range" id="r_spd" min="0" max="160" value="60" oninput="$('v_t_spd').innerText=this.value" onchange="ctrl('t_spd='+this.value)">
    </div>
    <div class="box">EOBD RX: <span id="e_rx">0</span> | TX: <span id="e_tx">0</span> | Last PID: 0x<span id="e_pid">00</span> | CAN Speed: <span id="c_spd">0</span></div>
  </div>
    <div class="card">
    <div class="ct">Обновление прошивки ESP32 (OTA .bin)</div>
    <form method="POST" action="/update" enctype="multipart/form-data" class="row">
      <input type="file" name="firmware" accept=".bin" required style="flex:1;color:#d1d5db">
      <button type="submit" class="btn">Прошить</button>
    </form>
  </div>
</div>
)HTML";
    static const char PAGE_JS[] PROGMEM = R"JS(
<script>
const $ = id => document.getElementById(id);
let st = {}, curTab = 0;

function openTab(idx) {
  curTab = idx;
  document.querySelectorAll('.tab').forEach((t, i) => t.classList.toggle('active', i === idx));
  document.querySelectorAll('.panel').forEach((p, i) => p.classList.toggle('active', i === idx));
}

async function ctrl(q) { await fetch('/api/ctrl?' + q); await refresh(); }
async function tog(k) { await ctrl(k + '=' + (st[k] ? 0 : 1)); }
async function sendUart() {
  await fetch('/api/send_uart?cmd=' + encodeURIComponent($('u_cmd').value) + '&data=' + encodeURIComponent($('u_dat').value));
  setTimeout(refresh, 150);
}
async function sendCan() {
  await fetch('/api/send_can?id=' + encodeURIComponent($('c_id').value) + '&data=' + encodeURIComponent($('c_dat').value));
  setTimeout(refresh, 150);
}
async function setSniffCfg() {
  await fetch('/api/sniff?fm=' + $('sn_fm').value + '&fs=' + encodeURIComponent($('sn_fs').value));
}
async function togSniff() {
  await setSniffCfg();
  await fetch('/api/sniff?en=' + (st.sn_en ? 0 : 1));
  await refresh();
}

async function refresh() {
  try {
    const r = await fetch('/api/status');
    st = await r.json();
    $('top_st').innerText = 'IGN:' + st.ign + ' ENG:' + st.eng + ' CAN:' + st.c_rx;

    $('r_rx').innerText = st.r_rx; $('r_tx').innerText = st.r_tx;
    $('r_err').innerText = st.r_err; $('r_unh').innerText = st.r_unh;
    $('b_pac').classList.toggle('on', !!st.p_ac);
    $('b_pdr').classList.toggle('on', !!st.p_door);
    if (curTab === 0 && st.rcmds) {
      let html = '';
      st.rcmds.forEach(c => {
        html += '<tr class="' + (c.unh ? 'unh' : '') + '"><td>' + c.dir + '</td><td>0x' + c.cmd + (c.unh ? ' (?)' : '') + '</td><td>' + c.cnt + '</td><td>' + c.hex + '</td></tr>';
      });
      $('r_tbl').innerHTML = html;
    }

    $('b_sn').classList.toggle('on', !!st.sn_en);
    $('b_sn').innerText = st.sn_en ? 'Запись лога: ИДЕТ...' : 'Запись лога: ВЫКЛ';
    $('sn_cnt').innerText = st.sn_cnt; $('sn_drp').innerText = st.sn_drp;
    if (document.activeElement.id !== 'sn_fs') $('sn_fs').value = st.sn_fs;
    $('c_rx').innerText = st.c_rx; $('u_rx').innerText = st.u_rx; $('u_last').innerText = st.u_last;

    $('ut_c').innerText = st.usb_txt_c; $('um_c').innerText = st.usb_tlm_c; $('ub_c').innerText = st.usb_bad;
    $('ut_raw').innerText = st.raw_txt; $('um_raw').innerText = st.raw_tlm;
    $('m_now').innerText = (st.artist && st.artist.trim() ? st.artist + ' - ' : '') + st.title;
    $('m_trk').innerText = st.trk; $('m_tm').innerText = st.tm;

    $('s_acc').innerText = st.p_acc ? 'ON (12V)' : 'OFF';
    $('b_ill').classList.toggle('on', !!st.f_ill);
    $('s_ill').innerText = st.p_ill ? 'ON (12V)' : 'OFF';
    $('b_rev').classList.toggle('on', !!st.f_rev);
    $('s_rev').innerText = st.p_rev ? 'ON (12V)' : 'OFF';
    $('b_ngt').classList.toggle('on', !!st.night);
    $('s_ngt').innerText = st.night ? 'ВКЛ' : 'ВЫКЛ';

    $('b_spd_ov').classList.toggle('on', !!st.spd_ov);
    $('s_spd_ov').innerText = st.spd_ov ? 'АКТИВЕН' : 'ВЫКЛ';
    $('b_t_eng').classList.toggle('on', !!st.t_eng);
    $('s_t_eng').innerText = st.t_eng ? '650 RPM' : 'СТОП';
    if (document.activeElement.id !== 'r_spd') {
      $('r_spd').value = st.t_spd; $('v_t_spd').innerText = st.t_spd;
    }
    $('e_rx').innerText = st.e_rx; $('e_tx').innerText = st.e_tx;
    $('e_pid').innerText = st.e_pid.toString(16).toUpperCase().padStart(2,'0');
    $('c_spd').innerText = st.spd;
  } catch(e) {
    $('top_st').innerText = 'API ERR';
  }
}
setInterval(refresh, 1000);
refresh();
</script></body></html>
)JS";

    server.setContentLength(CONTENT_LENGTH_UNKNOWN);
    server.send(200, "text/html; charset=utf-8", "");
    server.sendContent_P(PAGE_HTML);
    server.sendContent_P(PAGE_JS);
    server.sendContent("");
  });
}



void setup() {
Serial.begin(115200);
Serial.setTimeout(10);
Serial2.begin(38400, SERIAL_8N1, 16, 17);
delay(200);
pinMode(PIN_OUT_ACC, OUTPUT);
pinMode(PIN_OUT_ILL, OUTPUT);
pinMode(PIN_OUT_REV, OUTPUT);
digitalWrite(PIN_OUT_ACC, LOW);
digitalWrite(PIN_OUT_ILL, LOW);
digitalWrite(PIN_OUT_REV, LOW);
parseCustomCanFilter(canSniff.filterStr);
SPI.begin(SPI_SCK_PIN, SPI_MISO_PIN, SPI_MOSI_PIN, MCP_CS_PIN);
mcp2515 = new MCP2515(MCP_CS_PIN);
mcp2515->reset();
mcp2515->setBitrate(CAN_500KBPS, MCP_8MHZ);
mcp2515->setNormalMode();
twai_general_config_t g_config = TWAI_GENERAL_CONFIG_DEFAULT(TWAI_TX_PIN, TWAI_RX_PIN, TWAI_MODE_NORMAL);
twai_timing_config_t t_config = TWAI_TIMING_CONFIG_500KBITS();
twai_filter_config_t f_config = TWAI_FILTER_CONFIG_ACCEPT_ALL();
if (twai_driver_install(&g_config, &t_config, &f_config) == ESP_OK) twai_start();
setupWebUi();
}

inline void drainScaniaCan() {
  if (mcp2515 == nullptr) return;
  while (mcp2515->readMessage(&canMsgScania) == MCP2515::ERROR_OK) {
    parseScaniaCAN(canMsgScania);
  }
}

void loop() {
unsigned long now = millis();
  if (otaInProgress) {
    server.handleClient();
    return;
  }
drainScaniaCan();
if (mcp2515 != nullptr) {
while (mcp2515->readMessage(&canMsgScania) == MCP2515::ERROR_OK) {
parseScaniaCAN(canMsgScania);
}
}
bool acc_active = truck.ign_on || truck.acc_radio_mode ||
(lastIgnActiveTime > 0 && (now - lastIgnActiveTime < ACC_OFF_DELAY_MS));
bool ill_active = (acc_active && truck.ill_on) || (acc_active && cfg.force_ill);
bool rev_active = (acc_active && truck.rev_on) || (acc_active && cfg.force_rev);
digitalWrite(PIN_OUT_ACC, acc_active ? HIGH : LOW);
digitalWrite(PIN_OUT_ILL, ill_active ? HIGH : LOW);
digitalWrite(PIN_OUT_REV, rev_active ? HIGH : LOW);
// Строгое энергосбережение: Wi-Fi, веб-сервер и все активные задачи работают только при ACC = ON

  static bool webRunning = false;
  aus4ManagePower(now, acc_active, AP_SSID, AP_PASS);

  if (acc_active && !webRunning) {
    server.begin();
    webRunning = true;
  } else if (!acc_active && webRunning) {
    server.stop();
    webRunning = false;
  }

  aus4ProcessPeriodic(mcp2515, acc_active, truck.night_mode);

  if (acc_active) {
    if (webRunning) server.handleClient();
    drainScaniaCan();
    handleRadioUart();
    raisePollK2401(Serial2, true);
    serviceRaiseVehicleTelemetry(now);
    handleUsbBridge(now, acc_active, ill_active, rev_active);
    drainScaniaCan();
    handleEOBD();
  } else {

// При выключении ACC сбрасываем тестовые флаги и очищаем буферы
cfg.force_ill = false;
cfg.force_rev = false;
cfg.speed_override = false;
truck.night_mode = false;
canSniff.enabled = false;
raisePollK2401(Serial2, false);
while (Serial2.available()) Serial2.read();
while (Serial.available()) Serial.read();
delay(15);
}
}
