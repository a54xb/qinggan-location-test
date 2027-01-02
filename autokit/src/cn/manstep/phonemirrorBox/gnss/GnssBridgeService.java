package cn.manstep.phonemirrorBox.gnss;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public final class GnssBridgeService extends Service {
    private static final String TAG = "AutoKitGnssBridge";
    private static final Charset ASCII = Charset.forName("US-ASCII");
    private TurnByTurnLocationClient client;
    private BufferedWriter logWriter;
    private long previousElapsed = -1L;
    private double previousLat;
    private double previousLon;
    private boolean havePrevious;
    private long lastSourceTimestamp = Long.MIN_VALUE;
    private long lastSendErrorLog;
    private double lastDerivedSpeed;
    private double lastCourse;

    @Override public void onCreate() {
        super.onCreate();
        openLog();
        client = new TurnByTurnLocationClient(getApplicationContext(),
                new TurnByTurnLocationClient.Listener() {
                    @Override public void onStatus(String message) {
                        Log.i(TAG, message);
                        writeEvent("status," + csv(message));
                    }

                    @Override public void onLocation(long timestamp, int bearing, int speed,
                            double longitude, double latitude,
                            double rawLatitude, double rawLongitude,
                            double altitude, float accuracy, String extra) {
                        acceptLocation(timestamp, bearing, speed, longitude, latitude,
                                rawLatitude, rawLongitude, altitude, accuracy, extra);
                    }
                });
        client.connect();
        writeEvent("service_started");
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (client == null) {
            client = new TurnByTurnLocationClient(getApplicationContext(),
                    new TurnByTurnLocationClient.Listener() {
                        @Override public void onStatus(String message) {
                            Log.i(TAG, message);
                            writeEvent("status," + csv(message));
                        }
                        @Override public void onLocation(long timestamp, int bearing, int speed,
                                double longitude, double latitude,
                                double rawLatitude, double rawLongitude,
                                double altitude, float accuracy, String extra) {
                            acceptLocation(timestamp, bearing, speed, longitude, latitude,
                                    rawLatitude, rawLongitude, altitude, accuracy, extra);
                        }
                    });
            client.connect();
        }
        return START_STICKY;
    }

    private void acceptLocation(long timestamp, int bearing, int speedRaw,
            double longitude, double latitude, double rawLatitude, double rawLongitude,
            double altitude, float accuracy, String extra) {
        if (!validCoordinate(rawLatitude, rawLongitude)) {
            writeEvent("invalid_raw_coordinate," + timestamp);
            return;
        }
        if (timestamp != 0L && timestamp == lastSourceTimestamp) return;
        lastSourceTimestamp = timestamp;

        long elapsed = SystemClock.elapsedRealtime();
        double distance = Double.NaN;
        double derivedSpeed = Double.NaN;
        double derivedCourse = Double.NaN;

        if (havePrevious && elapsed > previousElapsed) {
            double dt = (elapsed - previousElapsed) / 1000.0;
            distance = distanceMeters(previousLat, previousLon, rawLatitude, rawLongitude);
            if (dt >= 0.25 && dt <= 5.0 && distance >= 0.0 && distance <= 200.0) {
                derivedSpeed = distance < 0.7 ? 0.0 : distance / dt;
                if (derivedSpeed <= 80.0) lastDerivedSpeed = derivedSpeed;
                else derivedSpeed = Double.NaN;
            }
            if (distance > 1.0 && distance <= 200.0) {
                derivedCourse = bearingDegrees(previousLat, previousLon, rawLatitude, rawLongitude);
                lastCourse = derivedCourse;
            }
        }
        previousLat = rawLatitude;
        previousLon = rawLongitude;
        previousElapsed = elapsed;
        havePrevious = true;

        if (!Double.isNaN(derivedSpeed)) lastDerivedSpeed = derivedSpeed;
        double speedForNmea = !Double.isNaN(derivedSpeed) ? derivedSpeed : Double.NaN;
        if (Double.isNaN(speedForNmea) && havePrevious && elapsed - previousElapsed < 250L) {
            speedForNmea = lastDerivedSpeed;
        }

        double courseForNmea;
        if (bearing >= 0 && bearing <= 359) {
            courseForNmea = bearing;
        } else if (!Double.isNaN(derivedCourse)) {
            courseForNmea = derivedCourse;
        } else {
            courseForNmea = lastCourse;
        }

        long utcMillis = toEpochMillis(timestamp);
        String nmea = buildNmea(rawLatitude, rawLongitude, altitude, accuracy,
                speedForNmea, courseForNmea, utcMillis);
        byte[] nmeaBytes = nmea.getBytes(ASCII);
        ByteBuffer payloadBuffer = ByteBuffer.allocate(4 + nmeaBytes.length).order(ByteOrder.LITTLE_ENDIAN);
        payloadBuffer.putInt(nmeaBytes.length);
        payloadBuffer.put(nmeaBytes);
        byte[] payload = payloadBuffer.array();

        boolean sent = sendThroughAutoKit(payload);
        writeFix(timestamp, bearing, speedRaw, longitude, latitude, rawLatitude, rawLongitude,
                altitude, accuracy, extra, distance, derivedSpeed, nmea, sent);

        if (!sent && SystemClock.elapsedRealtime() - lastSendErrorLog > 5000L) {
            lastSendErrorLog = SystemClock.elapsedRealtime();
            Log.i(TAG, "定位已收到，但当前不是可发送的 CarPlay/USB 会话；保留最新数据等待下一次回调");
        }
    }

    private boolean sendThroughAutoKit(byte[] payload) {
        try {
            Class<?> adapterManager = Class.forName("cn.manstep.phonemirrorBox.BoxInterface.d");
            Method method = adapterManager.getMethod("sendGnssData", byte[].class);
            Object result = method.invoke(null, (Object) payload);
            return Boolean.TRUE.equals(result);
        } catch (Throwable e) {
            Log.e(TAG, "AutoKit GNSS 发送入口不可用", e);
            return false;
        }
    }

    private String buildNmea(double lat, double lon, double altitude, float accuracy,
            double speedMps, double course, long utcMillis) {
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US);
        utc.setTimeInMillis(utcMillis);
        String time = String.format(Locale.US, "%02d%02d%02d.%02d",
                utc.get(Calendar.HOUR_OF_DAY), utc.get(Calendar.MINUTE),
                utc.get(Calendar.SECOND), utc.get(Calendar.MILLISECOND) / 10);
        String date = String.format(Locale.US, "%02d%02d%02d",
                utc.get(Calendar.DAY_OF_MONTH), utc.get(Calendar.MONTH) + 1,
                utc.get(Calendar.YEAR) % 100);

        String latValue = nmeaCoordinate(Math.abs(lat), true);
        String lonValue = nmeaCoordinate(Math.abs(lon), false);
        String ns = lat >= 0 ? "N" : "S";
        String ew = lon >= 0 ? "E" : "W";

        // Do not fabricate altitude, satellite count, or HDOP when the vehicle API does not provide them.
        String altitudeField = Double.isFinite(altitude) && Math.abs(altitude) > 0.1
                ? String.format(Locale.US, "%.1f", altitude) : "";
        String ggaBody = "GPGGA," + time + "," + latValue + "," + ns + "," +
                lonValue + "," + ew + ",1,,," + altitudeField + ",M,,M,,";
        String speedField = Double.isFinite(speedMps) && speedMps >= 0.0 && speedMps <= 80.0
                ? String.format(Locale.US, "%.2f", speedMps * 1.943844492) : "";
        String courseField = Double.isFinite(course) && course >= 0.0 && course < 360.0
                ? String.format(Locale.US, "%.1f", course) : "";
        String rmcBody = "GPRMC," + time + ",A," + latValue + "," + ns + "," +
                lonValue + "," + ew + "," + speedField + "," + courseField + "," + date + ",,,A";
        return withChecksum(ggaBody) + "\r\n" + withChecksum(rmcBody) + "\r\n";
    }

    private String withChecksum(String body) {
        int checksum = 0;
        for (int i = 0; i < body.length(); i++) checksum ^= body.charAt(i);
        return "$" + body + "*" + String.format(Locale.US, "%02X", checksum);
    }

    private String nmeaCoordinate(double value, boolean latitude) {
        int degrees = (int) Math.floor(value);
        double minutes = (value - degrees) * 60.0;
        return latitude
                ? String.format(Locale.US, "%02d%07.4f", degrees, minutes)
                : String.format(Locale.US, "%03d%07.4f", degrees, minutes);
    }

    private long toEpochMillis(long sourceTimestamp) {
        if (sourceTimestamp >= 946684800000L && sourceTimestamp <= 4102444800000L) {
            return sourceTimestamp;
        }
        if (sourceTimestamp >= 946684800L && sourceTimestamp <= 4102444800L) {
            return sourceTimestamp * 1000L;
        }
        return System.currentTimeMillis();
    }

    private boolean validCoordinate(double lat, double lon) {
        return Double.isFinite(lat) && Double.isFinite(lon) &&
                lat >= -90.0 && lat <= 90.0 && lon >= -180.0 && lon <= 180.0;
    }

    private double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double r = 6371000.0;
        double p1 = Math.toRadians(lat1);
        double p2 = Math.toRadians(lat2);
        double dp = Math.toRadians(lat2 - lat1);
        double dl = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dp / 2.0) * Math.sin(dp / 2.0) +
                Math.cos(p1) * Math.cos(p2) *
                Math.sin(dl / 2.0) * Math.sin(dl / 2.0);
        return 2.0 * r * Math.atan2(Math.sqrt(a), Math.sqrt(1.0 - a));
    }

    private double bearingDegrees(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1);
        double p2 = Math.toRadians(lat2);
        double dl = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dl) * Math.cos(p2);
        double x = Math.cos(p1) * Math.sin(p2) -
                Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        double value = Math.toDegrees(Math.atan2(y, x));
        return (value + 360.0) % 360.0;
    }

    private void openLog() {
        try {
            File dir = getExternalFilesDir(null);
            if (dir == null) dir = getFilesDir();
            if (!dir.exists()) dir.mkdirs();
            File file = new File(dir, "autokit_gnss_bridge.csv");
            boolean header = !file.exists() || file.length() == 0L;
            logWriter = new BufferedWriter(new FileWriter(file, true));
            if (header) {
                logWriter.write("receive_time_ms,source_timestamp,latitude_gcj02,longitude_gcj02,raw_latitude_wgs84,raw_longitude_wgs84,accuracy_raw,speed_raw,bearing_raw,altitude_raw,distance_m,speed_derived_mps,nmea_sent,send_ok,extra");
                logWriter.newLine();
                logWriter.flush();
            }
        } catch (Exception e) {
            Log.e(TAG, "无法创建 GNSS 日志", e);
        }
    }

    private void writeFix(long timestamp, int bearing, int speedRaw,
            double longitude, double latitude, double rawLatitude, double rawLongitude,
            double altitude, float accuracy, String extra, double distance,
            double derivedSpeed, String nmea, boolean sent) {
        String line = String.format(Locale.US,
                "%d,%d,%.10f,%.10f,%.10f,%.10f,%.3f,%d,%d,%.3f,%.3f,%.3f,%s,%s,%s",
                System.currentTimeMillis(), timestamp, latitude, longitude, rawLatitude, rawLongitude,
                accuracy, speedRaw, bearing, altitude, distance, derivedSpeed,
                csv(nmea), sent, csv(extra == null ? "" : extra));
        writeEvent(line);
    }

    private String csv(String value) {
        if (value == null) return "\"\"";
        return "\"" + value.replace("\"", "\"\"").replace("\r", " ").replace("\n", " ") + "\"";
    }

    private void writeEvent(String line) {
        try {
            if (logWriter != null) {
                logWriter.write(line);
                logWriter.newLine();
                logWriter.flush();
            }
        } catch (Exception e) {
            Log.e(TAG, "GNSS 日志写入失败", e);
        }
    }

    @Override public void onDestroy() {
        if (client != null) {
            client.disconnect();
            client = null;
        }
        try {
            if (logWriter != null) {
                logWriter.flush();
                logWriter.close();
                logWriter = null;
            }
        } catch (Exception ignored) {
        }
        writeEvent("service_stopped");
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
