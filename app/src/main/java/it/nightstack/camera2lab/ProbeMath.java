package it.nightstack.camera2lab;

import java.nio.ByteBuffer;

/** Platform-independent buffer and numerical checks. */
final class ProbeMath {
    static int byteCount(int w, int h) {
        if (w <= 0 || h <= 0 || (w&1)!=0 || (h&1)!=0) throw new IllegalArgumentException("Dimensioni YUV non pari");
        return Math.toIntExact(Math.multiplyExact((long)w,h)*3/2);
    }
    static void row(ByteBuffer plane, int rowStride, int pixelStride, int x, int y, int n, byte[] out) {
        if (n<1 || n>out.length || rowStride<=0 || pixelStride<=0 || x<0 || y<0) throw new IllegalArgumentException("Stride/crop non valido");
        long start=(long)plane.position()+(long)y*rowStride+(long)x*pixelStride;
        long end=start+(long)(n-1)*pixelStride;
        if(start<0 || end>=plane.limit()) throw new IllegalArgumentException("Piano YUV più corto del previsto");
        ByteBuffer b=plane.duplicate();
        if(pixelStride==1) { b.position((int)start); b.get(out,0,n); }
        else for(int i=0;i<n;i++) out[i]=b.get((int)(start+(long)i*pixelStride));
    }
    static void interleaveVu(byte[] u,byte[] v,byte[] out){if(u.length!=v.length||out.length!=u.length*2)throw new IllegalArgumentException("Dimensioni crominanza");for(int i=0;i<u.length;i++){out[i*2]=v[i];out[i*2+1]=u[i];}}
    static String verdict(Long requestedNs,Integer requestedIso,Long actualNs,Integer actualIso,Integer aeMode) {
        if(requestedNs==null || requestedIso==null) return "automatico";
        if(actualNs==null || actualIso==null || aeMode==null) return "metadati_incompleti";
        boolean exposure=Math.abs((double)actualNs-requestedNs)<=Math.max(2_000_000,requestedNs*.10);
        boolean iso=Math.abs((double)actualIso-requestedIso)<=Math.max(20,requestedIso*.10);
        return exposure&&iso&&aeMode==0?"coerente":"non_coerente";
    }
    static boolean contains(int[] a,int v) { if(a!=null) for(int i:a) if(i==v)return true; return false; }
    static int percentile(long[] hist,double fraction) { long n=0; for(long v:hist)n+=v; if(n==0)return -1; long target=Math.max(1,(long)Math.ceil(n*fraction)); long sum=0; for(int i=0;i<hist.length;i++){sum+=hist[i];if(sum>=target)return i;} return hist.length-1; }
}
