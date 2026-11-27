package it.nightstack.camera2lab;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.*;
import android.os.*;
import android.util.Range;
import android.util.Size;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static it.nightstack.camera2lab.Jsons.*;

/** Runs on a worker; Camera2 callbacks run on a distinct HandlerThread. No preview surface is
 * required for tests, avoiding unsupported preview + high-resolution stream combinations. */
final class LabRunner implements AutoCloseable {
    interface Listener {void status(String text);}
    static final int ALL=0, MANUAL=1, BURST=2, ISP=3, PREVIEW=4;
    static final int FRAME_COUNT=8;
    private final CameraManager manager; private final String id; private final Size size;
    private final File dir; private final Listener listener; private final AtomicBoolean cancel;
    private final HandlerThread thread=new HandlerThread("Camera2Lab callbacks"); private final Handler handler;
    private CameraCharacteristics chars; private CameraDevice device; private CameraCaptureSession session; private ImageReader reader;
    private volatile Batch active; private volatile String fatal;
    private final JSONArray tests=new JSONArray(); private final JSONObject report;
    private final HashSet<CaptureRequest.Key<?>> supported=new HashSet<>();
    private volatile boolean closed; private int orientation; private boolean front;
    private Long goodNs; private Integer goodIso; private int attemptedFrames;
    LabRunner(Context context,String id,Size size,File dir,AtomicBoolean cancel,Listener listener){
        this.manager=context.getSystemService(CameraManager.class);this.id=id;this.size=size;this.dir=dir;this.cancel=cancel;this.listener=listener;
        report=obj("schema",1,"app","Camera2 Lab 0.1.0","cameraId",id,"requestedSize",size,"tests",tests,"startedAtEpochMs",System.currentTimeMillis(),"sourceFormat","YUV_420_888","rawFileLayout","NV21, 8-bit Y then VU; no rotation, no range correction","manualTolerance","exposure ±10% or 2 ms; ISO ±10% or 20; AE result OFF required","warning","Metadata agreement does not establish physical exposure; compare luminance under fixed scene. YUV is ISP-processed, not RAW.");
        thread.start();handler=new Handler(thread.getLooper());
    }
    JSONObject run(int mode,JSONObject inventory){
        put(report,"inventory",inventory);put(report,"mode",mode);put(report,"state","running");
        try{
            chars=manager.getCameraCharacteristics(id);if(chars.getAvailableCaptureRequestKeys()!=null)supported.addAll(chars.getAvailableCaptureRequestKeys());
            Integer o=chars.get(CameraCharacteristics.SENSOR_ORIENTATION);orientation=o==null?0:o;front=Objects.equals(chars.get(CameraCharacteristics.LENS_FACING),CameraCharacteristics.LENS_FACING_FRONT);put(report,"sensorOrientation",orientation);put(report,"frontFacing",front);
            put(report,"manualSensorAdvertised",ProbeMath.contains(chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES),CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR));
            check(); open(); configure(); safeWarmup();
            Spec auto=new Spec("auto_baseline",null,null,null,null,null);
            execute("auto_baseline",Collections.singletonList(auto),false);
            if(mode!=PREVIEW){
                if(mode==ALL||mode==MANUAL||mode==BURST)manualSweep(mode==BURST);
                if(mode==ALL||mode==BURST){
                    if(goodNs==null)safeWarmup();
                    ArrayList<Spec> burst=new ArrayList<>();for(int i=0;i<FRAME_COUNT;i++)burst.add(new Spec("burst_"+(i+1),goodNs,goodIso,null,null,null));
                    execute("burst_8",burst,true);
                }
                if(mode==ALL||mode==ISP){safeWarmup();isp();}
            }
            int failed=0,complete=0;for(int i=0;i<tests.length();i++){JSONObject t=tests.optJSONObject(i);if(t==null)continue;String state=t.optString("status");if("failed".equals(state)||"partial".equals(state))failed++;if("complete".equals(state))complete++;}put(report,"state",cancel.get()?"cancelled":failed>0?(complete>0?"partial":"error"):"finished");
        }catch(Exception e){put(report,"state",cancel.get()?"cancelled":"error");put(report,"error",e.toString());listener.status("Interruzione: "+e.getMessage());}
        finally{close();put(report,"finishedAtEpochMs",System.currentTimeMillis());put(report,"attemptedFrames",attemptedFrames);}
        return report;
    }
    private void check()throws IOException{if(cancel.get())throw new IOException("Annullato");if(fatal!=null)throw new IOException(fatal);}
    private <T> T waitFuture(CompletableFuture<T> f,long timeout)throws Exception{long end=SystemClock.elapsedRealtime()+timeout;while(SystemClock.elapsedRealtime()<end){check();try{return f.get(200,TimeUnit.MILLISECONDS);}catch(TimeoutException ignored){}}throw new IOException("Timeout Camera2");}
    @SuppressLint("MissingPermission") private void open()throws Exception{
        listener.status("Apertura fotocamera "+id+"…");CompletableFuture<CameraDevice> future=new CompletableFuture<>();
        manager.openCamera(id,new CameraDevice.StateCallback(){
            @Override public void onOpened(CameraDevice camera){if(cancel.get()||future.isCancelled()||closed){camera.close();future.completeExceptionally(new IOException("Annullato"));}else future.complete(camera);}
            @Override public void onDisconnected(CameraDevice c){fatal="Fotocamera disconnessa";c.close();future.completeExceptionally(new IOException(fatal));}
            @Override public void onError(CameraDevice c,int e){fatal="Errore CameraDevice: "+e;c.close();future.completeExceptionally(new IOException(fatal));}
        },handler);
        try{device=waitFuture(future,10000);}catch(Exception e){future.cancel(false);CameraDevice d=null;try{d=future.getNow(null);}catch(Exception ignored){}if(d!=null)d.close();throw e;}
    }
    @SuppressWarnings("deprecation") private void configure()throws Exception{
        listener.status("Configurazione YUV "+size+"…");reader=ImageReader.newInstance(size.getWidth(),size.getHeight(),ImageFormat.YUV_420_888,3);
        reader.setOnImageAvailableListener(r->{try(Image im=r.acquireNextImage()){if(im==null)return;Batch b=active;if(b!=null&&!cancel.get())b.image(im);}catch(Exception e){Batch b=active;if(b!=null)b.errors.add("ImageReader: "+e);}},handler);
        CompletableFuture<CameraCaptureSession> future=new CompletableFuture<>();
        device.createCaptureSession(Collections.singletonList(reader.getSurface()),new CameraCaptureSession.StateCallback(){
            @Override public void onConfigured(CameraCaptureSession s){if(closed||cancel.get()||future.isCancelled()){s.close();future.completeExceptionally(new IOException("Annullato"));}else future.complete(s);}
            @Override public void onConfigureFailed(CameraCaptureSession s){s.close();future.completeExceptionally(new IOException("Configurazione YUV rifiutata dal driver: "+size));}
        },handler);
        try{session=waitFuture(future,15000);}catch(Exception e){future.cancel(false);try{CameraCaptureSession s=future.getNow(null);if(s!=null)s.close();}catch(Exception ignored){}throw e;}
    }
    private void safeWarmup()throws Exception{try{warmup();}catch(Exception e){check();put(report,"warmupWarning",e.toString());try{session.stopRepeating();}catch(Exception ignored){}listener.status("Stabilizzazione non disponibile; provo acquisizione singola");}}
    private void warmup()throws Exception{
        check();listener.status("Stabilizzazione esposizione e fuoco…");
        CaptureRequest.Builder b=base(CameraDevice.TEMPLATE_PREVIEW);b.setTag("warmup");
        final java.util.concurrent.atomic.AtomicInteger converged=new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger observed=new java.util.concurrent.atomic.AtomicInteger();
        session.setRepeatingRequest(b.build(),new CameraCaptureSession.CaptureCallback(){@Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest r,TotalCaptureResult t){observed.incrementAndGet();Integer ae=t.get(CaptureResult.CONTROL_AE_STATE);Integer af=t.get(CaptureResult.CONTROL_AF_STATE);boolean aeOk=ae!=null&&(ae==CaptureResult.CONTROL_AE_STATE_CONVERGED||ae==CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED||ae==CaptureResult.CONTROL_AE_STATE_LOCKED);boolean afOk=af==null||af!=CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN&&af!=CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN;if(aeOk&&afOk)converged.incrementAndGet();else converged.set(0);}},handler);
        long start=SystemClock.elapsedRealtime();try{while(SystemClock.elapsedRealtime()-start<3500){check();if(SystemClock.elapsedRealtime()-start>=1000&&converged.get()>=3)break;Thread.sleep(100);}}finally{session.stopRepeating();}
        // Pending preview frames are closed without saving; later unmatched frames are discarded by timestamp.
        Thread.sleep(500);check();put(report,"lastWarmup",obj("elapsedMs",SystemClock.elapsedRealtime()-start,"results",observed.get(),"consecutiveConverged",converged.get()));
    }
    private <T> void set(CaptureRequest.Builder b,CaptureRequest.Key<T> key,T v){if(supported.contains(key))b.set(key,v);}
    private CaptureRequest.Builder base(int template)throws CameraAccessException{
        CaptureRequest.Builder b=device.createCaptureRequest(template);b.addTarget(reader.getSurface());
        set(b,CaptureRequest.CONTROL_MODE,CaptureRequest.CONTROL_MODE_AUTO);set(b,CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON);set(b,CaptureRequest.FLASH_MODE,CaptureRequest.FLASH_MODE_OFF);set(b,CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION,0);set(b,CaptureRequest.CONTROL_AWB_MODE,CaptureRequest.CONTROL_AWB_MODE_AUTO);
        if(ProbeMath.contains(chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES),CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE))set(b,CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        set(b,CaptureRequest.CONTROL_ENABLE_ZSL,false);
        return b;
    }
    private boolean manualPossible(){return supported.contains(CaptureRequest.SENSOR_EXPOSURE_TIME)&&supported.contains(CaptureRequest.SENSOR_SENSITIVITY)&&supported.contains(CaptureRequest.CONTROL_AE_MODE)&&ProbeMath.contains(chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES),CaptureRequest.CONTROL_AE_MODE_OFF)&&chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)!=null&&chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)!=null;}
    private void manualSweep(boolean shortSweep)throws Exception{
        if(!manualPossible()){tests.put(obj("name","manual_sweep","status","skipped","reason","Chiavi, range o modalità AE OFF non dichiarati"));return;}
        long[] ms=shortSweep?new long[]{400,200,60}:new long[]{60,100,200,300,400,400,400};int[] iso=shortSweep?new int[]{3200,3200,3200}:new int[]{3200,3200,3200,3200,3200,1600,800};
        Range<Long> er=chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);Range<Integer> ir=chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
        for(int i=0;i<ms.length;i++){check();long ns=ms[i]*1_000_000;String name="manual_"+ms[i]+"ms_iso"+iso[i];if(!er.contains(ns)||!ir.contains(iso[i])){tests.put(obj("name",name,"status","skipped","reason","Fuori range dichiarato","requestedExposureNs",ns,"requestedIso",iso[i]));continue;}
            JSONObject test=execute(name,Collections.singletonList(new Spec(name,ns,iso[i],null,null,null)),false);
            JSONArray frames=test.optJSONArray("frames");JSONObject f=frames==null?null:frames.optJSONObject(0);
            if(f!=null&&f.optBoolean("sizeMatches")&&"paired".equals(f.optString("status"))&&"coerente".equals(f.optString("manualVerdict"))&&(goodNs==null||ns>goodNs||ns==goodNs&&iso[i]>goodIso)){goodNs=ns;goodIso=iso[i];if(shortSweep)break;}
        }
        put(report,"longestCoherentManual",goodNs==null?null:obj("exposureNs",goodNs,"iso",goodIso));
    }
    private void isp()throws Exception{
        int[] nr=chars.get(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES),edge=chars.get(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES),tone=chars.get(CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES);
        // Use a coherent manual pair if one was verified; otherwise auto is explicitly labeled.
        for(int v:new int[]{0,1,2,3})if(ProbeMath.contains(nr,v)&&supported.contains(CaptureRequest.NOISE_REDUCTION_MODE))execute("isp_noise_"+v,Collections.singletonList(new Spec("noise_"+v,goodNs,goodIso,v,null,null)),false);
        for(int v:new int[]{0,1,2})if(ProbeMath.contains(edge,v)&&supported.contains(CaptureRequest.EDGE_MODE))execute("isp_edge_"+v,Collections.singletonList(new Spec("edge_"+v,goodNs,goodIso,null,v,null)),false);
        // FAST / HIGH_QUALITY only: custom curve or gamma would need separately specified curves.
        for(int v:new int[]{1,2})if(ProbeMath.contains(tone,v)&&supported.contains(CaptureRequest.TONEMAP_MODE))execute("isp_tonemap_"+v,Collections.singletonList(new Spec("tonemap_"+v,goodNs,goodIso,null,null,v)),false);
    }
    private static final class Spec {
        final String name;final Long ns;final Integer iso,nr,edge,tone;
        Spec(String name,Long ns,Integer iso,Integer nr,Integer edge,Integer tone){this.name=name;this.ns=ns;this.iso=iso;this.nr=nr;this.edge=edge;this.tone=tone;}
    }
    private CaptureRequest request(Spec spec,int index)throws Exception{
        CaptureRequest.Builder b=base(CameraDevice.TEMPLATE_STILL_CAPTURE);b.setTag(index);
        if(spec.ns!=null){b.set(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_OFF);b.set(CaptureRequest.SENSOR_EXPOSURE_TIME,spec.ns);b.set(CaptureRequest.SENSOR_SENSITIVITY,spec.iso);
            StreamConfigurationMap map=chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);long min=map==null?0:map.getOutputMinFrameDuration(ImageFormat.YUV_420_888,size);long duration=Math.max(spec.ns,min);Long max=chars.get(CameraCharacteristics.SENSOR_INFO_MAX_FRAME_DURATION);if(max==null||duration<=max)set(b,CaptureRequest.SENSOR_FRAME_DURATION,duration);
        }
        if(spec.nr!=null)b.set(CaptureRequest.NOISE_REDUCTION_MODE,spec.nr);if(spec.edge!=null)b.set(CaptureRequest.EDGE_MODE,spec.edge);if(spec.tone!=null)b.set(CaptureRequest.TONEMAP_MODE,spec.tone);
        return b.build();
    }
    private Boolean matchMode(Integer requested,Integer actual){return actual==null?null:requested.equals(actual);}
    private JSONObject requestJson(CaptureRequest r){JSONObject out=obj();for(CaptureRequest.Key<?> k:r.getKeys())try{put(out,k.getName(),r.get(k));}catch(Exception ignored){}return out;}
    private JSONObject resultJson(TotalCaptureResult t){JSONObject out=obj();for(CaptureResult.Key<?> k:t.getKeys())try{put(out,k.getName(),t.get(k));}catch(Exception ignored){}return out;}
    private final class Saved {final File file;final JSONObject info;Saved(File f,JSONObject j){file=f;info=j;}}
    private final class Batch {
        final File folder;final int expected;final Map<Long,Saved> images=new ConcurrentHashMap<>();final Map<Integer,TotalCaptureResult> results=new ConcurrentHashMap<>();final List<String> errors=Collections.synchronizedList(new ArrayList<>());volatile boolean done;volatile boolean aborted;
        Batch(File folder,int expected){this.folder=folder;this.expected=expected;}
        void image(Image im){if(images.size()>=expected+6){errors.add("Buffer extra ignorato");return;}long timestamp=im.getTimestamp();File f=new File(folder,"pending_"+timestamp+".nv21");try{JSONObject j=YuvFiles.save(im,f);images.put(timestamp,new Saved(f,j));}catch(Exception e){errors.add("YUV: "+e);f.delete();}}
        int paired(){int n=0;for(TotalCaptureResult t:results.values()){Long ts=t.get(CaptureResult.SENSOR_TIMESTAMP);if(ts!=null&&images.containsKey(ts))n++;}return n;}
    }
    private JSONObject execute(String name,List<Spec> specs,boolean burst)throws Exception{
        check();listener.status("Test · "+name.replace('_',' '));File folder=new File(dir,name);if(!folder.mkdirs())throw new IOException("Impossibile creare cartella "+name);
        JSONObject test=obj("name",name,"expectedFrames",specs.size(),"kind",burst?"captureBurst":"capture","status","running");tests.put(test);JSONArray frames=new JSONArray(),requested=new JSONArray();put(test,"frames",frames);put(test,"requests",requested);
        Batch batch=new Batch(folder,specs.size());long start=SystemClock.elapsedRealtimeNanos();long endCapture=start;ArrayList<CaptureRequest> reqs=new ArrayList<>();
        try{
            for(int i=0;i<specs.size();i++){CaptureRequest r=request(specs.get(i),i);reqs.add(r);requested.put(requestJson(r));}
            active=batch;attemptedFrames+=reqs.size();
            CameraCaptureSession.CaptureCallback cb=new CameraCaptureSession.CaptureCallback(){
                @Override public void onCaptureCompleted(CameraCaptureSession s,CaptureRequest r,TotalCaptureResult t){Object tag=r.getTag();if(tag instanceof Integer)batch.results.put((Integer)tag,t);}
                @Override public void onCaptureFailed(CameraCaptureSession s,CaptureRequest r,CaptureFailure f){batch.errors.add("CaptureFailure tag="+r.getTag()+" reason="+f.getReason()+" frame="+f.getFrameNumber());}
                @Override public void onCaptureSequenceCompleted(CameraCaptureSession s,int seq,long f){batch.done=true;}
                @Override public void onCaptureSequenceAborted(CameraCaptureSession s,int seq){batch.aborted=true;batch.done=true;}
            };
            if(burst)session.captureBurst(reqs,cb,handler);else session.capture(reqs.get(0),cb,handler);
            long deadline=SystemClock.elapsedRealtime()+Math.max(12000,specs.size()*2000L+6000);long doneAt=0;
            while(batch.paired()<specs.size()||!batch.done){check();if(batch.done){if(doneAt==0)doneAt=SystemClock.elapsedRealtime();if(SystemClock.elapsedRealtime()-doneAt>3000)break;}if(SystemClock.elapsedRealtime()>deadline){batch.errors.add("Timeout acquisizione");break;}Thread.sleep(30);}
            endCapture=SystemClock.elapsedRealtimeNanos();
            if(!batch.done){try{session.abortCaptures();}catch(Exception ignored){}}
        }catch(Exception e){batch.errors.add(e.toString());endCapture=SystemClock.elapsedRealtimeNanos();try{session.abortCaptures();}catch(Exception ignored){} }
        finally{active=null; // ensure the callback already writing a frame finishes before reading/deleting files
            CountDownLatch drained=new CountDownLatch(1);handler.post(drained::countDown);if(!drained.await(10,TimeUnit.SECONDS))throw new IOException("Timeout salvataggio buffer");}
        long minTs=Long.MAX_VALUE,maxTs=Long.MIN_VALUE;int matched=0,coherent=0;ArrayList<Long> timestamps=new ArrayList<>();ArrayList<File> rawFiles=new ArrayList<>();ArrayList<JSONObject> rawInfos=new ArrayList<>();
        for(int i=0;i<specs.size();i++){
            Spec spec=specs.get(i);TotalCaptureResult t=batch.results.get(i);JSONObject f=obj("index",i+1,"name",spec.name,"requestedExposureNs",spec.ns,"requestedIso",spec.iso,"requestedNoiseMode",spec.nr,"requestedEdgeMode",spec.edge,"requestedTonemapMode",spec.tone);frames.put(f);
            if(t==null){put(f,"status","missing_result");continue;}
            Long ts=t.get(CaptureResult.SENSOR_TIMESTAMP),ns=t.get(CaptureResult.SENSOR_EXPOSURE_TIME);Integer iso=t.get(CaptureResult.SENSOR_SENSITIVITY),ae=t.get(CaptureResult.CONTROL_AE_MODE);
            put(f,"result",resultJson(t));put(f,"timestampNs",ts);put(f,"actualExposureNs",ns);put(f,"actualIso",iso);put(f,"actualAeMode",ae);put(f,"actualFrameDurationNs",t.get(CaptureResult.SENSOR_FRAME_DURATION));put(f,"actualNoiseMode",t.get(CaptureResult.NOISE_REDUCTION_MODE));put(f,"actualEdgeMode",t.get(CaptureResult.EDGE_MODE));put(f,"actualTonemapMode",t.get(CaptureResult.TONEMAP_MODE));put(f,"manualVerdict",ProbeMath.verdict(spec.ns,spec.iso,ns,iso,ae));
            if(spec.nr!=null)put(f,"noiseModeMatches",matchMode(spec.nr,t.get(CaptureResult.NOISE_REDUCTION_MODE)));if(spec.edge!=null)put(f,"edgeModeMatches",matchMode(spec.edge,t.get(CaptureResult.EDGE_MODE)));if(spec.tone!=null)put(f,"tonemapModeMatches",matchMode(spec.tone,t.get(CaptureResult.TONEMAP_MODE)));
            Saved saved=ts==null?null:batch.images.remove(ts);if(saved==null){put(f,"status","missing_timestamp_matched_image");continue;}
            int w=saved.info.optInt("width"),h=saved.info.optInt("height");File raw=new File(folder,String.format(Locale.US,"frame_%02d.nv21",i+1));File jpg=new File(folder,String.format(Locale.US,"frame_%02d.jpg",i+1));
            if(!saved.file.renameTo(raw)){raw=saved.file;}put(f,"yuv",saved.info);put(f,"nv21",name+"/"+raw.getName());put(f,"sizeMatches",w==size.getWidth()&&h==size.getHeight());
            rawFiles.add(raw);rawInfos.add(saved.info);matched++;if(w==size.getWidth()&&h==size.getHeight()&&"coerente".equals(f.optString("manualVerdict")))coherent++;
            timestamps.add(ts);minTs=Math.min(minTs,ts);maxTs=Math.max(maxTs,ts);put(f,"status","paired");
            if(!cancel.get())try{YuvFiles.jpeg(raw,jpg,w,h,orientation);put(f,"jpeg",name+"/"+jpg.getName());}catch(Exception e){jpg.delete();put(f,"jpegError",e.toString());}
        }
        int unmatched=batch.images.size();for(Saved extra:batch.images.values())extra.file.delete();
        Collections.sort(timestamps);JSONArray intervals=new JSONArray();for(int i=1;i<timestamps.size();i++)intervals.put((timestamps.get(i)-timestamps.get(i-1))/1e6);
        put(test,"frameIntervalsMs",intervals);put(test,"captureAndBufferWriteMs",(endCapture-start)/1e6);put(test,"totalIncludingJpegMs",(SystemClock.elapsedRealtimeNanos()-start)/1e6);put(test,"matchedFrames",matched);put(test,"coherentManualFrames",coherent);put(test,"unmatchedImagesDiscarded",unmatched);put(test,"errors",new ArrayList<>(batch.errors));put(test,"sequenceCompleted",batch.done&&!batch.aborted);put(test,"status",cancel.get()?"cancelled":matched==specs.size()&&batch.done&&!batch.aborted?"complete":matched>0?"partial":"failed");
        if(timestamps.size()>1&&maxTs>minTs)put(test,"sensorTimestampFps",(timestamps.size()-1)*1e9/(maxTs-minTs));
        if(burst&&!cancel.get()&&rawFiles.size()>1){JSONArray deltas=new JSONArray();for(int i=1;i<rawFiles.size();i++){JSONObject a=rawInfos.get(i-1),b=rawInfos.get(i);int w=a.optInt("width"),h=a.optInt("height");if(w!=b.optInt("width")||h!=b.optInt("height"))continue;try{deltas.put(YuvFiles.temporalDifference(rawFiles.get(i-1),rawFiles.get(i),w,h));}catch(Exception e){deltas.put(obj("error",e.toString()));}}put(test,"temporalLumaDifferences",deltas);put(test,"temporalDifferenceNote","Unregistered same-pixel differences on weak gradients; motion, AE changes and processing also affect them. Not a calibrated sensor noise estimate.");}
        return test;
    }
    @Override public void close(){if(closed)return;closed=true;active=null;try{if(session!=null){try{session.stopRepeating();}catch(Exception ignored){}try{session.abortCaptures();}catch(Exception ignored){}session.close();}}catch(Exception ignored){}try{if(device!=null)device.close();}catch(Exception ignored){}try{if(reader!=null)reader.close();}catch(Exception ignored){}thread.quitSafely();try{thread.join(3000);}catch(InterruptedException e){Thread.currentThread().interrupt();}}
}
