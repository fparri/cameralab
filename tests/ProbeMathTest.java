package it.nightstack.camera2lab;
import java.nio.ByteBuffer;
import java.util.Arrays;
public class ProbeMathTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args){
        check(ProbeMath.byteCount(4000,3000)==18_000_000);
        byte[] vu=new byte[4];ProbeMath.interleaveVu(new byte[]{1,2},new byte[]{3,4},vu);check(Arrays.equals(vu,new byte[]{3,1,4,2}));
        try{ProbeMath.byteCount(3,4);throw new AssertionError();}catch(IllegalArgumentException expected){}
        byte[] buf={9,1,99,2,99,3,99,88,4,99,5,99,6,99,88};ByteBuffer b=ByteBuffer.wrap(buf);b.position(1);byte[] out=new byte[3];ProbeMath.row(b,7,2,0,1,3,out);check(Arrays.equals(out,new byte[]{4,5,6}));check(b.position()==1);
        ByteBuffer planar=ByteBuffer.wrap(new byte[]{1,2,3,99,4,5,6,99});ProbeMath.row(planar,4,1,1,1,2,out);check(out[0]==5&&out[1]==6);
        try{ProbeMath.row(planar,4,1,2,3,2,out);throw new AssertionError();}catch(IllegalArgumentException expected){}
        check(ProbeMath.verdict(400000000L,3200,399000000L,3190,0).equals("coerente"));
        check(ProbeMath.verdict(400000000L,3200,60000000L,3200,0).equals("non_coerente"));
        check(ProbeMath.verdict(400000000L,3200,400000000L,3200,1).equals("non_coerente"));
        check(ProbeMath.verdict(400000000L,3200,null,3200,0).equals("metadati_incompleti"));
        check(ProbeMath.verdict(null,null,60000000L,3200,1).equals("automatico"));
        long[] hist=new long[256];hist[0]=1;hist[20]=8;hist[255]=1;check(ProbeMath.percentile(hist,.5)==20);check(ProbeMath.percentile(hist,.95)==255);check(ProbeMath.contains(new int[]{0,6,9},6));check(!ProbeMath.contains(null,1));
        System.out.println("PASS: NV21 size, planar/strided rows, offsets, bounds, metadata verdict, histogram, capability checks");
    }
}
