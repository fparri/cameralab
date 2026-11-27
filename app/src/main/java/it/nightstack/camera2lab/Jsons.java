package it.nightstack.camera2lab;
import org.json.*;
import java.lang.reflect.Array;
import android.util.*;
final class Jsons {
    static JSONObject obj(Object... pairs){ JSONObject o=new JSONObject(); for(int i=0;i<pairs.length;i+=2) put(o,(String)pairs[i],pairs[i+1]); return o; }
    static void put(JSONObject o,String k,Object v){try{o.put(k,value(v));}catch(JSONException e){throw new IllegalArgumentException(k,e);}}
    static Object value(Object v){
        if(v==null)return JSONObject.NULL;
        if(v instanceof JSONObject || v instanceof JSONArray || v instanceof String || v instanceof Boolean)return v;
        if(v instanceof Number){double d=((Number)v).doubleValue(); return Double.isFinite(d)?v:String.valueOf(v);}
        if(v instanceof Range<?>){Range<?> r=(Range<?>)v; return obj("lower",r.getLower(),"upper",r.getUpper());}
        if(v instanceof Size){Size s=(Size)v; return obj("width",s.getWidth(),"height",s.getHeight());}
        if(v.getClass().isArray()){JSONArray a=new JSONArray();for(int i=0;i<Array.getLength(v);i++)a.put(value(Array.get(v,i)));return a;}
        if(v instanceof Iterable<?>){JSONArray a=new JSONArray();for(Object x:(Iterable<?>)v)a.put(value(x));return a;}
        return String.valueOf(v);
    }
}
