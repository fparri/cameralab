package it.nightstack.camera2lab;
import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Build;
import android.util.Size;
import org.json.*;
import java.util.*;
import static it.nightstack.camera2lab.Jsons.*;
final class Capabilities {
    static Size[] sizes(CameraCharacteristics c,int format){
        StreamConfigurationMap m=c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        LinkedHashSet<Size> a=new LinkedHashSet<>();if(m!=null){try{Size[] s=m.getOutputSizes(format);if(s!=null)Collections.addAll(a,s);}catch(Exception ignored){}try{Size[] s=m.getHighResolutionOutputSizes(format);if(s!=null)Collections.addAll(a,s);}catch(Exception ignored){}}
        ArrayList<Size> out=new ArrayList<>(a);out.sort(Comparator.comparingLong((Size s)->(long)s.getWidth()*s.getHeight()).reversed());return out.toArray(new Size[0]);
    }
    static String level(Integer l){ if(l==null)return "?"; switch(l){case 0:return "LIMITED";case 1:return "FULL";case 2:return "LEGACY";case 3:return "LEVEL_3";case 4:return "EXTERNAL";default:return String.valueOf(l);} }
    static String facing(Integer f){return f==null?"?":f==1?"Posteriore":f==0?"Anteriore":"Esterna";}
    static JSONObject inspect(CameraManager manager){
        JSONArray cameras=new JSONArray();JSONObject root=obj("device",obj("manufacturer",Build.MANUFACTURER,"model",Build.MODEL,"board",Build.BOARD,"hardware",Build.HARDWARE,"sdk",Build.VERSION.SDK_INT,"release",Build.VERSION.RELEASE),"cameras",cameras);
        try{for(String id:manager.getCameraIdList()){JSONObject o=obj("id",id);cameras.put(o);try{
            CameraCharacteristics c=manager.getCameraCharacteristics(id);put(o,"level",level(c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)));put(o,"facing",facing(c.get(CameraCharacteristics.LENS_FACING)));put(o,"physicalIds",c.getPhysicalCameraIds());
            JSONObject values=obj();for(CameraCharacteristics.Key<?> k:c.getKeys()){try{put(values,k.getName(),c.get(k));}catch(Exception e){put(values,k.getName(),obj("error",e.toString()));}}put(o,"characteristics",values);
            JSONArray rq=new JSONArray(),rs=new JSONArray(),session=new JSONArray();if(c.getAvailableCaptureRequestKeys()!=null)for(CaptureRequest.Key<?> k:c.getAvailableCaptureRequestKeys())rq.put(k.getName());if(c.getAvailableCaptureResultKeys()!=null)for(CaptureResult.Key<?> k:c.getAvailableCaptureResultKeys())rs.put(k.getName());if(c.getAvailableSessionKeys()!=null)for(CaptureRequest.Key<?> k:c.getAvailableSessionKeys())session.put(k.getName());put(o,"requestKeys",rq);put(o,"resultKeys",rs);put(o,"sessionKeys",session);
            StreamConfigurationMap m=c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);JSONArray streams=new JSONArray();if(m!=null)for(int f:m.getOutputFormats())for(Size s:sizes(c,f)){JSONObject stream=obj("format",f,"size",s);try{put(stream,"minFrameDurationNs",m.getOutputMinFrameDuration(f,s));put(stream,"stallNs",m.getOutputStallDuration(f,s));Size[] hi=m.getHighResolutionOutputSizes(f);put(stream,"highResolution",hi!=null&&Arrays.asList(hi).contains(s));}catch(Exception e){put(stream,"error",e.toString());}streams.put(stream);}put(o,"streams",streams);
            if(Build.VERSION.SDK_INT>=31){try{CameraExtensionCharacteristics ec=manager.getCameraExtensionCharacteristics(id);JSONArray ext=new JSONArray();for(int e:ec.getSupportedExtensions()){JSONObject x=obj("id",e,"name",extensionName(e));for(int format:new int[]{ImageFormat.JPEG,ImageFormat.YUV_420_888})try{put(x,"sizes_"+format,ec.getExtensionSupportedSizes(e,format));}catch(Exception ex){put(x,"error_"+format,ex.toString());}ext.put(x);}put(o,"extensions",ext);}catch(Exception e){put(o,"extensionsError",e.toString());}}else put(o,"extensionsError","Richiede API 31");
        }catch(Exception e){put(o,"error",e.toString());}}}catch(Exception e){put(root,"error",e.toString());}return root;
    }
    static String extensionName(int e){switch(e){case 0:return "AUTO";case 1:return "FACE_RETOUCH";case 2:return "BOKEH";case 3:return "HDR";case 4:return "NIGHT";default:return "EXT_"+e;}}
}
