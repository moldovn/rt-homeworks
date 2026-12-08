package ssatr.service;

import java.util.concurrent.BlockingQueue;

/**
 * Preia mesajele de un anumit tip ("telemetry", "alarm" sau "status") din coada
 * inbox, le salvează și actualizează dashboard-ul.
 *
 * Formatul mesajelor (câmpuri separate prin ";"):
 *   telemetry:  deviceId;timestamp;temperatura
 *   alarm:      deviceId;timestamp;temperatura;prag
 *   status:     deviceId;timestamp;text
 */
public class MessageProcessor implements Runnable {

    private final String kind;
    private final BlockingQueue<String> inbox;
    private final CsvStorage storage;
    private final Dashboard dashboard;

    public MessageProcessor(String kind, BlockingQueue<String> inbox, CsvStorage storage, Dashboard dashboard) {
        this.kind = kind;
        this.inbox = inbox;
        this.storage = storage;
        this.dashboard = dashboard;
    }

    @Override
    public void run() {
        // TODO 4: într-o buclă:
        //   - preluați un mesaj: inbox.take()
        //   - salvați mesajul în fișierul CSV: storage.append(kind, mesaj)
        //     (CsvStorage este gata implementată)
        //   - actualizați dashboard-ul, în funcție de kind
        //   - alarmele și confirmările se afișează imediat în consolă
        //   - un mesaj greșit (format invalid) nu trebuie să oprească thread-ul
        while (true) {
            String message;
            try {
                message = inbox.take();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            storage.append(kind, message);
            try {
                process(message);
            } catch (RuntimeException e) {
                System.out.println("[" + kind + "] mesaj invalid ignorat: '" + message + "' (" + e.getMessage() + ")");
            }
        }
    }

    private void process(String message) {
        String[] f = message.split(";", kind.equals("status") ? 3 : -1);
        String deviceId = f[0];
        long timestamp = Long.parseLong(f[1]);
        switch (kind) {
            case "telemetry":
                require(f, 3);
                dashboard.updateTelemetry(deviceId, timestamp, Double.parseDouble(f[2]));
                break;
            case "alarm":
                require(f, 4);
                double t = Double.parseDouble(f[2]);
                double thr = Double.parseDouble(f[3]);
                dashboard.updateAlarm(deviceId, timestamp);
                System.out.printf("*** ALARMĂ %s: %.2f > prag %.2f%n", deviceId, t, thr);
                break;
            case "status":
                require(f, 3);
                dashboard.updateStatus(deviceId, timestamp, f[2]);
                System.out.println(">>> " + deviceId + ": " + f[2]);
                break;
            default:
                throw new IllegalArgumentException("tip necunoscut " + kind);
        }
    }

    private static void require(String[] f, int n) {
        if (f.length != n) throw new IllegalArgumentException("așteptam " + n + " câmpuri, am primit " + f.length);
    }
}
