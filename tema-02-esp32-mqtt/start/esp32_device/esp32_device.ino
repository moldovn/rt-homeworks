// Device-ul IoT din tema 01, de data aceasta pe un ESP32-C3 Super Mini.
//
// Aceeași logică și același protocol ca device-simulator din tema 01, cu trei
// taskuri FreeRTOS în loc de trei thread-uri Java:
//
//   task periodic --(coada de alarme)--> task sporadic
//        |                                     |
//        +---- telemetry ---> MQTT <--- alarm -+
//                              |
//                          commands --> command_received() --(coada de comenzi)--> task aperiodic ---> status
//
// Gata implementate (nu trebuie modificate):
//   config.h         setările: Wi-Fi, broker, STUDENT, valorile inițiale; DEVICE_ID
//                    se citește din adresa MAC a plăcii
//   connection.h/cpp Wi-Fi, ora exactă (SNTP), clientul MQTT, mqtt_publish(), epoch_ms()
//
// Așa cum este, schița se conectează la Wi-Fi și la broker și afișează pe
// Serial comenzile primite. Taskurile le scrieți voi: TODO 0 ... TODO 3.
// Exemplele de pornire sunt în laboratorul 0 din rt-labs-esp32c3; vezi
// exemple/README.md din folderul temei.
//
// Placa: ESP32C3 Dev Module, USB CDC On Boot: Enabled. Serial Monitor: 115200 baud.

#include "config.h"
#include "connection.h"

// Temperatura cipului, în °C, de la senzorul intern al ESP32-C3.
// Este temperatura siliciului, nu a camerei: imediat după pornirea Wi-Fi-ului
// poate fi în jur de 50 °C, apoi scade în câteva minute spre 35-40 °C.
// Rezoluția este de aproximativ 1 °C. Ca să provocați alarme, puneți pragul
// cu SET_THRESHOLD cu un grad sub valoarea citită.
float read_temperature(void) {
    return temperatureRead();
}

// ---------------------------------------------------------------- stare comună
// Perioada și pragul: scrise de taskul aperiodic, citite de taskul periodic.
// volatile + tipuri de 32 de biți: pe ESP32-C3 (RISC-V pe 32 de biți) citirea
// și scrierea lor sunt atomice, deci nu e nevoie de mutex.
static volatile uint32_t g_period_ms = PERIOD_MS_INITIAL;
static volatile float g_threshold = THRESHOLD_INITIAL;

// Elementul cozii de alarme: temperatura și pragul de la momentul detecției,
// copiate prin valoare (ca în tema 01: alarma conține pragul cu care s-a comparat).
struct AlarmEvent {
    float temperature;
    float threshold;
};

// Elementul cozii de comenzi: textul însuși, nu un pointer (text din
// command_received() e valid doar în timpul apelului).
struct Command {
    char text[COMMAND_MAX_LEN];
};

static QueueHandle_t g_alarm_queue = NULL;
static QueueHandle_t g_command_queue = NULL;

// Priorități: între 2 și 19. Taskul periodic are perioada cea mai mică (T = 2 s)
// și termene hard -> prioritatea cea mai mare. Sporadicul are termene hard, dar
// apare cel mult o dată la 5 s -> imediat sub. Aperiodicul are doar termene
// soft ("cât mai repede") -> cea mai mică.
static const UBaseType_t PRIO_PERIODIC = 5;
static const UBaseType_t PRIO_SPORADIC = 4;
static const UBaseType_t PRIO_APERIODIC = 3;
static const uint32_t STACK_BYTES = 4096;

// ---------------------------------------------------------------- TODO 1: periodic
static void periodic_task(void* arg) {
    (void)arg;
    TickType_t last = xTaskGetTickCount();  // r_0
    uint32_t k = 0;
    for (;;) {
        float t = read_temperature();
        float thr = g_threshold;

        char msg[96];
        snprintf(msg, sizeof(msg), "%s;%lld;%.2f", DEVICE_ID, (long long)epoch_ms(), t);
        mqtt_publish("telemetry", msg);
        Serial.printf("[periodic] job #%lu T=%lu ms -> %s\n", (unsigned long)k++, (unsigned long)g_period_ms, msg);

        if (t > thr) {
            AlarmEvent ev = {t, thr};
            if (xQueueSend(g_alarm_queue, &ev, 0) != pdTRUE) {  // timeout 0: nu ne blocăm
                Serial.println("[periodic] coada de alarme plină, eveniment pierdut");
            }
        }

        // așteptare absolută: următoarea eliberare = last + T, apoi last avansează.
        // T este citit la fiecare job, deci SET_INTERVAL are efect de la următoarea eliberare.
        xTaskDelayUntil(&last, pdMS_TO_TICKS(g_period_ms));
    }
}

// ---------------------------------------------------------------- TODO 2: sporadic
static void sporadic_task(void* arg) {
    (void)arg;
    bool first = true;
    uint32_t last_release = 0;
    for (;;) {
        AlarmEvent ev;
        xQueueReceive(g_alarm_queue, &ev, portMAX_DELAY);
        uint32_t now = millis();  // timp monoton (epoch_ms() poate sări la resincronizare)
        uint32_t since = now - last_release;

        if (!first && since < MIN_INTERARRIVAL_MS) {
            Serial.printf("[sporadic] RESPINS: %.2f > %.2f, la %lu ms după ultima alarmă (min %lu ms)\n",
                          ev.temperature, ev.threshold, (unsigned long)since, (unsigned long)MIN_INTERARRIVAL_MS);
            continue;
        }
        first = false;
        last_release = now;

        char msg[96];
        snprintf(msg, sizeof(msg), "%s;%lld;%.2f;%.2f", DEVICE_ID, (long long)epoch_ms(), ev.temperature,
                 ev.threshold);
        mqtt_publish("alarm", msg);
        Serial.printf("[sporadic] ALARMĂ publicată: %s (R = %lu ms)\n", msg, (unsigned long)(millis() - now));
    }
}

// ---------------------------------------------------------------- TODO 3: aperiodic
// Execută o comandă și scrie confirmarea ("OK ..." sau "ERROR ...") în result.
static void execute_command(const char* text, char* result, size_t size) {
    char name[24] = "";
    char param[32] = "";
    char extra[8] = "";
    int n = sscanf(text, "%23s %31s %7s", name, param, extra);

    if (n <= 0) {
        snprintf(result, size, "ERROR comanda goala");
    } else if (n == 3) {
        snprintf(result, size, "ERROR prea multi parametri: %s", text);
    } else if (strcmp(name, "SET_INTERVAL") == 0) {
        char* end = NULL;
        long ms = strtol(param, &end, 10);
        if (n != 2 || *end != '\0') {
            snprintf(result, size, "ERROR parametru invalid: %s", n == 2 ? param : "(lipsa)");
        } else if (ms < 100 || ms > 60000) {
            snprintf(result, size, "ERROR interval in afara [100, 60000] ms: %ld", ms);
        } else {
            g_period_ms = (uint32_t)ms;
            snprintf(result, size, "OK SET_INTERVAL %ld", ms);
        }
    } else if (strcmp(name, "SET_THRESHOLD") == 0) {
        char* end = NULL;
        float v = strtof(param, &end);
        if (n != 2 || *end != '\0') {
            snprintf(result, size, "ERROR parametru invalid: %s", n == 2 ? param : "(lipsa)");
        } else {
            g_threshold = v;
            snprintf(result, size, "OK SET_THRESHOLD %.2f", v);
        }
    } else if (strcmp(name, "RESET") == 0 && n == 1) {
        g_period_ms = PERIOD_MS_INITIAL;
        g_threshold = THRESHOLD_INITIAL;
        snprintf(result, size, "OK RESET");
    } else if (strcmp(name, "STATUS") == 0 && n == 1) {
        snprintf(result, size, "OK STATUS interval=%lu threshold=%.2f", (unsigned long)g_period_ms, g_threshold);
    } else {
        snprintf(result, size, "ERROR comanda necunoscuta: %s", text);
    }
}

static void aperiodic_task(void* arg) {
    (void)arg;
    for (;;) {
        Command cmd;
        xQueueReceive(g_command_queue, &cmd, portMAX_DELAY);  // un job pentru fiecare comandă

        char result[96];
        execute_command(cmd.text, result, sizeof(result));

        char msg[160];
        snprintf(msg, sizeof(msg), "%s;%lld;%s", DEVICE_ID, (long long)epoch_ms(), result);
        mqtt_publish("status", msg);
        Serial.printf("[aperiodic] %s -> %s\n", cmd.text, result);
    }
}

// Apelată de clientul MQTT pentru fiecare comandă primită (vezi connection.h).
// Rulează pe taskul clientului MQTT: doar copiază comanda în coadă, fără să se
// blocheze; execuția este jobul taskului aperiodic.
void command_received(const char* text) {
    Serial.printf("[mqtt] comandă primită: %s\n", text);
    Command cmd;
    strncpy(cmd.text, text, sizeof(cmd.text) - 1);
    cmd.text[sizeof(cmd.text) - 1] = '\0';
    if (xQueueSend(g_command_queue, &cmd, 0) != pdTRUE) {
        Serial.println("[mqtt] coada de comenzi plină, comandă pierdută");
    }
}

void setup() {
    Serial.begin(115200);
    // Fără așteptare la scriere: cu placa la USB, dar fără Serial Monitor deschis,
    // fiecare Serial.printf() ar aștepta până la 2 s să fie citit și ar întârzia
    // taskul care scrie. Așa, textul pe care nu-l citește nimeni se pierde.
    Serial.setTxTimeoutMs(0);
    uint32_t t = millis();
    while (!Serial && millis() - t < 3000) delay(10);  // așteptăm Serial Monitor, cel mult 3 s
    delay(200);
    Serial.println();
    Serial.printf("=== tema 02: STUDENT %s, DEVICE_ID %s ===\n", STUDENT, DEVICE_ID);

    wifi_connect();
    time_sync();

    // TODO 0 (a): cozile, înainte de mqtt_start() (de acolo încolo pot sosi comenzi)
    g_alarm_queue = xQueueCreate(8, sizeof(AlarmEvent));
    g_command_queue = xQueueCreate(8, sizeof(Command));
    if (g_alarm_queue == NULL || g_command_queue == NULL) {
        Serial.println("EROARE: nu s-au putut crea cozile");
        for (;;) delay(1000);
    }

    mqtt_start();

    // TODO 0 (b): taskurile, după mqtt_start(), ca primele mesaje să nu se piardă
    xTaskCreate(periodic_task, "periodic", STACK_BYTES, NULL, PRIO_PERIODIC, NULL);
    xTaskCreate(sporadic_task, "sporadic", STACK_BYTES, NULL, PRIO_SPORADIC, NULL);
    xTaskCreate(aperiodic_task, "aperiodic", STACK_BYTES, NULL, PRIO_APERIODIC, NULL);
}

void loop() {
    // Totul se face în taskuri: loop() nu are nimic de făcut.
    delay(1000);
}
