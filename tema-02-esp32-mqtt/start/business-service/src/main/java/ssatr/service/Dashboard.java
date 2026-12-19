package ssatr.service;

import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Ultima stare cunoscută a fiecărui device: ultima temperatură, momentul
 * ultimului mesaj, numărul de alarme etc.
 *
 * Este actualizată de thread-urile MessageProcessor și citită de CommandConsole,
 * deci toate metodele sunt synchronized pe același obiect.
 */
public class Dashboard {

    private static class DeviceState {
        double lastTemperature = Double.NaN;
        long lastMessageMs;
        int alarms;
        String lastStatus = "-";
    }

    // TreeMap: device-urile apar sortate după ID în tabel
    private final Map<String, DeviceState> devices = new TreeMap<>();

    private DeviceState state(String deviceId, long timestamp) {
        DeviceState s = devices.computeIfAbsent(deviceId, id -> new DeviceState());
        s.lastMessageMs = Math.max(s.lastMessageMs, timestamp);
        return s;
    }

    public synchronized void updateTelemetry(String deviceId, long timestamp, double temperature) {
        state(deviceId, timestamp).lastTemperature = temperature;
    }

    public synchronized void updateAlarm(String deviceId, long timestamp) {
        state(deviceId, timestamp).alarms++;
    }

    public synchronized void updateStatus(String deviceId, long timestamp, String text) {
        state(deviceId, timestamp).lastStatus = text;
    }

    /** Afișează un tabel cu starea tuturor device-urilor. */
    public synchronized void print() {
        if (devices.isEmpty()) {
            System.out.println("(niciun device încă)");
            return;
        }
        long now = System.currentTimeMillis();
        System.out.printf("%-16s %8s %15s %7s  %s%n", "DEVICE", "TEMP", "ULTIMUL MESAJ", "ALARME", "ULTIMUL STATUS");
        for (Map.Entry<String, DeviceState> e : devices.entrySet()) {
            DeviceState s = e.getValue();
            long ageS = Math.max(0, (now - s.lastMessageMs) / 1000);
            System.out.printf(Locale.US, "%-16s %8.2f %15s %7d  %s%n",
                    e.getKey(), s.lastTemperature, "acum " + ageS + " s", s.alarms, s.lastStatus);
        }
    }
}
