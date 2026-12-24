import app.mapasenal.core.*;
import java.awt.*; import java.awt.image.BufferedImage; import javax.imageio.ImageIO; import java.io.File;
public class Diag {
  public static void main(String[] a) throws Exception {
    RecordedSession s = RecordedSession.load(a[0]);
    MapResult r = s.build();
    int sc = 8, W = r.width, H = r.height;
    BufferedImage img = new BufferedImage(W*sc, H*sc, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = img.createGraphics(); g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    int[] col = {0x202020, 0xd8d8c8, 0x3050d0, 0xd09040};
    for (int z=0; z<H; z++) for (int x=0; x<W; x++) { g.setColor(new Color(col[r.type[z*W+x]])); g.fillRect(x*sc, z*sc, sc, sc); }
    g.setStroke(new BasicStroke(2)); g.setColor(new Color(0x008000));
    float[] p = r.pathXZ;
    for (int i=2; i+1<p.length; i+=2) g.drawLine(px(r,p[i-2],sc), pz(r,p[i-1],sc), px(r,p[i],sc), pz(r,p[i+1],sc));
    g.setStroke(new BasicStroke(3)); g.setColor(Color.RED);
    int k=0;
    for (WallSegment w : r.walls) { g.drawLine(px(r,w.x1,sc), pz(r,w.z1,sc), px(r,w.x2,sc), pz(r,w.z2,sc));
      g.drawString(""+k, px(r,w.x1,sc), pz(r,w.z1,sc));
      System.out.printf("wall %d (%.2f,%.2f)-(%.2f,%.2f) len %.2f%n", k++, w.x1,w.z1,w.x2,w.z2, Math.hypot(w.x2-w.x1,w.z2-w.z1)); }
    g.setColor(Color.MAGENTA);
    for (DetectedObject o : r.objects) { System.out.printf("obj %d c(%.2f,%.2f) %.2fx%.2f h %.2f area %.2f elev %b%n", o.id,o.cx,o.cz,o.length,o.width,o.height,o.area,o.elevated);
      g.drawString(""+o.id, px(r,o.cx,sc), pz(r,o.cz,sc)); }
    System.out.printf("grid %dx%d origin %.2f,%.2f floor %.2f ceil %.2f dom %.1f%n", W,H,r.originX,r.originZ,r.floorY,r.ceilingY,Math.toDegrees(r.dominantAngle));
    ImageIO.write(img, "png", new File(a[1]));
  }
  static int px(MapResult r, float x, int sc){ return (int)((x-r.originX)/r.cell*sc); }
  static int pz(MapResult r, float z, int sc){ return (int)((z-r.originZ)/r.cell*sc); }
}
