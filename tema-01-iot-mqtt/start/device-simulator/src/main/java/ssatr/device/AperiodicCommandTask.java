package ssatr.device;

import java.util.Locale;
import java.util.concurrent.BlockingQueue;

/**
 * TASK APERIODIC: execută comenzile primite de la business service.
 *
 * Comenzile sosesc oricând, pe MQTT, fără un interval minim între ele, și sunt
 * puse în coada commands. Fiecare comandă eliberează un job al taskului.
 * Comenzi care trebuie suportate:
 *
 *   SET_INTERVAL <ms>       schimbă perioada T a taskului periodic
 *   SET_THRESHOLD <valoare> schimbă pragul de alarmă
 *   RESET                   readuce senzorul la valoarea inițială
 *   STATUS                  raportează perioada și pragul curente
 *
 * După executarea fiecărei comenzi, device-ul publică pe Config.statusTopic(deviceId)
 * o confirmare: "deviceId;timestamp;text", de exemplu
 * "device-1;1727600000000;OK SET_INTERVAL 1000".
 */
public class AperiodicCommandTask implements Runnable {

    private final String deviceId;
    private final TemperatureSensor sensor;
    private final MqttConnection mqtt;
    private final BlockingQueue<String> commands;
    private final PeriodicTelemetryTask periodic;

    public AperiodicCommandTask(String deviceId, TemperatureSensor sensor, MqttConnection mqtt,
                                BlockingQueue<String> commands, PeriodicTelemetryTask periodic) {
        this.deviceId = deviceId;
        this.sensor = sensor;
        this.mqtt = mqtt;
        this.commands = commands;
        this.periodic = periodic;
    }

    @Override
    public void run() {
        // TODO 3: implementați taskul aperiodic:
        //   - preluați comenzile din coadă: commands.take()
        //   - separați numele comenzii de parametru: command.split(" ")
        //   - executați comanda (periodic.setPeriodMs(...), sensor.reset() etc.)
        //   - publicați confirmarea pe Config.statusTopic(deviceId)
        //   - o comandă necunoscută sau un parametru invalid nu trebuie să
        //     oprească taskul: publicați "ERROR <motiv>"
        //
        // Vezi exemplul exemple/01-taskuri/.../AperiodicTaskExample.java
        try {
            while (true) {
                String command = commands.take().trim();
                String result;
                try {
                    result = execute(command);
                } catch (RuntimeException e) {
                    // comandă greșită: raportăm, dar taskul continuă
                    result = "ERROR " + e.getMessage();
                }
                String msg = deviceId + ";" + System.currentTimeMillis() + ";" + result;
                mqtt.publish(Config.statusTopic(deviceId), msg);
                System.out.println("[aperiodic] " + command + " -> " + result);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String execute(String command) {
        String[] parts = command.split("\\s+");
        String name = parts[0].toUpperCase(Locale.ROOT);
        switch (name) {
            case "SET_INTERVAL": {
                long ms = parseLong(parts);
                if (ms < 100 || ms > 60_000) throw new IllegalArgumentException("interval in afara [100, 60000] ms: " + ms);
                periodic.setPeriodMs(ms);
                return "OK SET_INTERVAL " + ms;
            }
            case "SET_THRESHOLD": {
                double v = parseDouble(parts);
                periodic.setThreshold(v);
                return String.format(Locale.US, "OK SET_THRESHOLD %.2f", v);
            }
            case "RESET":
                sensor.reset();
                return "OK RESET";
            case "STATUS":
                return String.format(Locale.US, "OK STATUS interval=%d threshold=%.2f",
                        periodic.getPeriodMs(), periodic.getThreshold());
            default:
                throw new IllegalArgumentException("comanda necunoscuta: " + command);
        }
    }

    private static long parseLong(String[] parts) {
        if (parts.length != 2) throw new IllegalArgumentException("lipseste parametrul: " + parts[0]);
        try {
            return Long.parseLong(parts[1]);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("parametru invalid: " + parts[1]);
        }
    }

    private static double parseDouble(String[] parts) {
        if (parts.length != 2) throw new IllegalArgumentException("lipseste parametrul: " + parts[0]);
        try {
            return Double.parseDouble(parts[1]);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("parametru invalid: " + parts[1]);
        }
    }
}
