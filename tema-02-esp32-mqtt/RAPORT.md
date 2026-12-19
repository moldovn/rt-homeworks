# Tema 02 – Device-ul IoT pe ESP32-C3 cu FreeRTOS

Raport: ce s-a făcut, cum funcționează, cum se testează.

## 1. Pe scurt

| Ce | Stare |
|----|-------|
| TODO 0 – structura (cozi, taskuri, priorități) | gata |
| TODO 1 – task periodic (telemetrie, `xTaskDelayUntil`) | gata |
| TODO 2 – task sporadic (alarme, interval minim 5 s) | gata |
| TODO 3 – task aperiodic (comenzi) + `command_received()` | gata |
| business-service (TODO 4–6 din tema 01) | copiat din tema 01, compilat |
| Compilare `arduino-cli` (ESP32-C3) | fără erori și fără warning-uri |
| Flash pe placă | făcut; placa pornește (`DEVICE_ID esp32-f83830`) |
| Test cap-coadă pe broker | **în așteptare**: trebuie rețeaua Wi-Fi (`iot-demo` nu e vizibilă acasă) |

`STUDENT = "moldovan-alexandru"` în `config.h` și în `Config.java`.

## 2. Mediul de lucru

- `arduino-cli` instalat local în `~/tools/arduino`, cu core-ul `esp32` 3.3.13.
- Placa: FQBN `esp32:esp32:esp32c3:CDCOnBoot=cdc` (ESP32C3 Dev Module, USB CDC On Boot: Enabled).
- Placa este atașată în WSL prin `usbipd` (busid 2-4) și apare ca `/dev/ttyACM0`.
- Placa reseta la fiecare 7–8 s. Cauza: flash-ul gol sau invalid declanșa watchdog-ul de boot. După flash-ul unui firmware valid, problema a dispărut.
- Intrare în download mode: ții BOOT (stânga), apeși RST (dreapta), apoi eliberezi BOOT. După flash se iese cu `esptool --after watchdog-reset`.

## 3. Ce face fiecare TODO

### TODO 0 – structura

- Se creează două cozi de lungime 8, **înainte** de `mqtt_start()`, pentru ca o comandă venită imediat după conectare să aibă unde intra:
  - `AlarmEvent{temperature, threshold}` pentru alarme;
  - `Command{char text[64]}` pentru comenzi.
- Cele trei taskuri pornesc **după** `mqtt_start()`, fiecare cu stivă de 4096 B.
- Priorități: periodic 5 > sporadic 4 > aperiodic 3. Taskul cu termenul cel mai strâns (telemetria pe grilă) are prioritatea cea mai mare. Sporadicul este tratat ca un periodic cu T = 5 s. Aperiodicul nu are termen, deci primește prioritatea cea mai mică.

### TODO 1 – task periodic

- `xTaskDelayUntil(&last, T)` dă **așteptare absolută**: eliberările rămân pe grila k·T, fără derivă.
- La fiecare job citește senzorul intern de temperatură și publică `deviceId;epoch_ms;temp` pe `telemetry`.
- Dacă temperatura depășește pragul, trimite `{temp, prag}` cu `xQueueSend(..., 0)`. Timeout-ul 0 înseamnă că jobul nu se blochează niciodată.
- `g_period_ms` și `g_threshold` sunt `volatile` și se citesc la fiecare job.

### TODO 2 – task sporadic

- Ia evenimentele din coadă cu `xQueueReceive(portMAX_DELAY)`.
- Respinge evenimentele care vin la mai puțin de `MIN_INTERARRIVAL_MS = 5000` ms de ultima alarmă publicată.
- Altfel publică `deviceId;epoch_ms;temp;prag` pe `alarm`.
- Pragul vine **în eveniment**, la fel ca în tema 01: alarma conține pragul cu care s-a făcut comparația.

### TODO 3 – task aperiodic

- `command_received()` rulează pe taskul clientului MQTT. Funcția doar copiază textul și face `xQueueSend(..., 0)`. Dacă coada e plină, comanda se pierde și se afișează un mesaj pe Serial.
- Taskul aperiodic parsează comanda cu `sscanf` / `strtol` / `strtof`. Acceptă `SET_INTERVAL` (100–60000), `SET_THRESHOLD`, `RESET`, `STATUS`.
- Publică pe `status` `OK ...` sau `ERROR <motiv>` și continuă.

## 4. Compilare și flash

```bash
A=~/tools/arduino/arduino-cli
$A compile --fqbn esp32:esp32:esp32c3:CDCOnBoot=cdc start/esp32_device
$A upload  --fqbn esp32:esp32:esp32c3:CDCOnBoot=cdc -p /dev/ttyACM0 start/esp32_device
. ~/tools/env.sh; cd start/business-service && mvn -q compile exec:java
```

Rezultat pe Serial după flash:

```
=== tema 02: STUDENT moldovan-alexandru, DEVICE_ID esp32-f83830 ===
[wifi] conectare la iot-demo ...
[wifi] rețele vizibile: DIGI-93ek, ...
```

## 5. Ce mai rămâne

1. Puneți temporar în `config.h` rețeaua voastră (2.4 GHz) sau hotspot-ul telefonului, apoi faceți flash.
2. Porniți business-service și rulați aceleași teste ca la tema 01: `show`, `esp32-f83830 SET_INTERVAL 1000`, `SET_THRESHOLD 20` (ca să apară alarme), `STATUS`, `FOO`.
3. **Înainte de commit, puneți înapoi `iot-demo` / `demo123!` în `config.h`.** Parola rețelei voastre nu se urcă în fork.

## 6. Predare

Copiați `start/` în fork, în `tema-02-esp32-mqtt/`, faceți commit și push, apoi puneți commit ID-ul ca comentariu în Teams și apăsați Turn in.
