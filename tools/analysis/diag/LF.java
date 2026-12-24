package app.mapasenal.core;
public class LF { public static void main(String[] a) throws Exception {
  RecordedSession s = RecordedSession.load(a[0]);
  int total=s.cloud.size(); float[] x=new float[total],y=new float[total],z=new float[total]; int[] n={0};
  s.cloud.forEach((ix,iy,iz,c)->{ if(c>=2){int k=n[0]++; x[k]=(ix+.5f)*.05f; y[k]=(iy+.5f)*.05f; z[k]=(iz+.5f)*.05f;}});
  LocalFloor lf = LocalFloor.estimate(x,y,z,n[0],s.path,1f,.05f);
  System.out.printf("camH %.2f ref %.2f spread %.2f%n", lf.cameraHeight, lf.reference(), lf.levelSpread());
  for (int r=0;r<lf.height;r++){ StringBuilder b=new StringBuilder(String.format("%5.1f ", lf.z0+r)); for(int c=0;c<lf.width;c++) b.append(String.format("%6.2f",lf.floor[r*lf.width+c])); System.out.println(b);} }}
