package ssatr.device;

import java.util.Locale;
import java.util.concurrent.BlockingQueue;

/**
 * TASK SPORADIC: tratează alarmele de temperatură.
 *
 * Evenimentele sosesc în coada alarmEvents (puse de taskul periodic).
 * Intervalul minim între sosiri este MIN_INTERARRIVAL_MS: între două eliberări
 * ale taskului (două alarme publicate) trebuie să treacă cel puțin atât.
 * Intervalul este impus de cod: evenimentele care sosesc mai des sunt
 * respinse, ca să nu fie inundat brokerul.
 */
public class SporadicAlarmTask implements Runnable {

    static final long MIN_INTERARRIVAL_MS = 5000;

    private final String deviceId;
    private final MqttConnection mqtt;
    private final BlockingQueue<double[]> alarmEvents;

    public SporadicAlarmTask(String deviceId, MqttConnection mqtt, BlockingQueue<double[]> alarmEvents) {
        this.deviceId = deviceId;
        this.mqtt = mqtt;
        this.alarmEvents = alarmEvents;
    }

    @Override
    public void run() {
        // TODO 2: implementați taskul sporadic:
        //   - așteptați un eveniment: alarmEvents.take()
        //   - dacă de la ultima eliberare au trecut mai puțin de
        //     MIN_INTERARRIVAL_MS, respingeți evenimentul (afișați un mesaj)
        //   - altfel publicați pe Config.alarmTopic(deviceId) mesajul
        //     "deviceId;timestamp;temperatura;prag"
        //     (pragul curent poate fi transmis împreună cu temperatura sau
        //      citit din PeriodicTelemetryTask; alegeți și justificați în raport)
        //
        // Vezi exemplul exemple/01-taskuri/.../SporadicTaskExample.java
        long lastReleaseNs = 0;
        boolean first = true;
        try {
            while (true) {
                double[] ev = alarmEvents.take();
                long arrival = System.nanoTime();
                long sinceMs = (arrival - lastReleaseNs) / 1_000_000;

                if (!first && sinceMs < MIN_INTERARRIVAL_MS) {
                    System.out.printf(Locale.US, "[sporadic] RESPINS: %.2f > %.2f, la %d ms după ultima alarmă (min %d ms)%n",
                            ev[0], ev[1], sinceMs, MIN_INTERARRIVAL_MS);
                    continue;
                }
                first = false;
                lastReleaseNs = arrival;

                String msg = String.format(Locale.US, "%s;%d;%.2f;%.2f", deviceId, System.currentTimeMillis(), ev[0], ev[1]);
                mqtt.publish(Config.alarmTopic(deviceId), msg);
                long responseMs = (System.nanoTime() - arrival) / 1_000_000;
                System.out.println("[sporadic] ALARMĂ publicată: " + msg + " (R = " + responseMs + " ms)");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
