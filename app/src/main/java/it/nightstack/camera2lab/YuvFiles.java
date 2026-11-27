package it.nightstack.camera2lab;
import android.graphics.*;
import android.media.Image;
import android.media.ExifInterface;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import org.json.JSONObject;
import static it.nightstack.camera2lab.Jsons.*;
final class YuvFiles {
    static JSONObject save(Image im,File dest)throws IOException{
        Rect r=im.getCropRect();int w=r.width(),h=r.height();ProbeMath.byteCount(w,h);if((r.left&1)!=0||(r.top&1)!=0)throw new IOException("Crop YUV non allineato a 2 pixel");
        Image.Plane[] p=im.getPlanes();if(p.length!=3)throw new IOException("Tre piani YUV attesi");
        byte[] y=new byte[w],u=new byte[w/2],v=new byte[w/2],vu=new byte[w];long[] hist=new long[256];long sum=0;double squares=0;
        try(BufferedOutputStream out=new BufferedOutputStream(new FileOutputStream(dest),128*1024)){
            ByteBuffer yb=p[0].getBuffer(),ub=p[1].getBuffer(),vb=p[2].getBuffer();
            for(int j=0;j<h;j++){ProbeMath.row(yb,p[0].getRowStride(),p[0].getPixelStride(),r.left,r.top+j,w,y);out.write(y);for(byte a:y){int k=a&255;hist[k]++;sum+=k;squares+=(double)k*k;}}
            for(int j=0;j<h/2;j++){ProbeMath.row(ub,p[1].getRowStride(),p[1].getPixelStride(),r.left/2,r.top/2+j,w/2,u);ProbeMath.row(vb,p[2].getRowStride(),p[2].getPixelStride(),r.left/2,r.top/2+j,w/2,v);ProbeMath.interleaveVu(u,v,vu);out.write(vu);}
        }catch(IOException|RuntimeException e){dest.delete();throw e;}
        long n=(long)w*h,low=0,high=0;for(int i=0;i<16;i++)low+=hist[i];for(int i=250;i<256;i++)high+=hist[i];
        return obj("width",w,"height",h,"imageWidth",im.getWidth(),"imageHeight",im.getHeight(),"crop",r.toShortString(),"timestampNs",im.getTimestamp(),"packing","NV21 Y + VU; original samples, no rotation or range conversion","rowStrides",new int[]{p[0].getRowStride(),p[1].getRowStride(),p[2].getRowStride()},"pixelStrides",new int[]{p[0].getPixelStride(),p[1].getPixelStride(),p[2].getPixelStride()},"bytes",dest.length(),"yMean",sum/(double)n,"yStdSpatial",Math.sqrt(Math.max(0,squares/n-Math.pow(sum/(double)n,2))),"yP05",ProbeMath.percentile(hist,.05),"yMedian",ProbeMath.percentile(hist,.5),"yP95",ProbeMath.percentile(hist,.95),"yBelow16Fraction",low/(double)n,"yAtLeast250Fraction",high/(double)n,"yHistogram",hist);
    }
    static JSONObject temporalDifference(File a,File b,int w,int h)throws IOException{
        long[] hist=new long[256];long samples=0;double sq=0;byte[] prev=new byte[w],cur=new byte[w],other=new byte[w];
        try(RandomAccessFile fa=new RandomAccessFile(a,"r");RandomAccessFile fb=new RandomAccessFile(b,"r")){
            for(int y=2;y<h-1;y+=8){fa.seek((long)(y-1)*w);fa.readFully(prev);fa.readFully(cur);fb.seek((long)y*w);fb.readFully(other);
                for(int x=2;x<w-1;x+=8){int l=cur[x]&255;if(Math.abs(l-(cur[x-1]&255))>5||Math.abs(l-(cur[x+1]&255))>5||Math.abs(l-(prev[x]&255))>5)continue;int d=Math.abs(l-(other[x]&255));hist[d]++;samples++;sq+=(double)d*d;}}
        }
        return obj("first",a.getName(),"second",b.getName(),"sampleCount",samples,"medianAbsoluteDifference",ProbeMath.percentile(hist,.5),"p95AbsoluteDifference",ProbeMath.percentile(hist,.95),"rmsDifference",samples>0?Math.sqrt(sq/samples):null);
    }
    static void jpeg(File raw,File jpg,int w,int h,int orientation)throws IOException{
        byte[] data=Files.readAllBytes(raw.toPath());if(data.length!=ProbeMath.byteCount(w,h))throw new IOException("Dimensione NV21 non valida");
        try(OutputStream out=new BufferedOutputStream(new FileOutputStream(jpg))){if(!new YuvImage(data,ImageFormat.NV21,w,h,null).compressToJpeg(new Rect(0,0,w,h),95,out))throw new IOException("YuvImage fallita");}
        int exif=orientation==90?ExifInterface.ORIENTATION_ROTATE_90:orientation==180?ExifInterface.ORIENTATION_ROTATE_180:orientation==270?ExifInterface.ORIENTATION_ROTATE_270:ExifInterface.ORIENTATION_NORMAL;
        ExifInterface ei=new ExifInterface(jpg.getPath());ei.setAttribute(ExifInterface.TAG_ORIENTATION,String.valueOf(exif));ei.saveAttributes();
    }
}
