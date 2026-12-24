import app.mapasenal.core.*;
public class Frac { public static void main(String[] a) throws Exception {
  for (String n : a) { MapResult r = RecordedSession.load(n).build(); int f=0,o=0,w=0;
    for (byte t : r.type) { if (t==MapResult.FREE) f++; if (t==MapResult.OBJECT) o++; if (t==MapResult.WALL) w++; }
    double maxRect=0; for (DetectedObject d : r.objects) maxRect=Math.max(maxRect,d.length*d.width);
    System.out.printf("%s free %d obj %d wall %d freeFrac %.2f maxRect %.2f stats %s%n", n,f,o,w,(double)f/(f+o),maxRect, r.stats[Metric.WIFI_RSSI.ordinal()]==null?"-":(r.stats[Metric.WIFI_RSSI.ordinal()].median+" "+r.stats[Metric.WIFI_RSSI.ordinal()].min+" "+r.stats[Metric.WIFI_RSSI.ordinal()].max)); }
}}
