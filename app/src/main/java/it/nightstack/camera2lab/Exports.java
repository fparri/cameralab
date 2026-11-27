package it.nightstack.camera2lab;
import android.content.*;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import org.json.JSONObject;
final class Exports {
    static void writeReport(File dir,JSONObject report)throws Exception{Files.write(new File(dir,"report.json").toPath(),report.toString(2).getBytes(StandardCharsets.UTF_8));}
    static Uri publish(Context ctx,File dir,String name)throws IOException{
        ContentResolver resolver=ctx.getContentResolver();ContentValues v=new ContentValues();v.put(MediaStore.MediaColumns.DISPLAY_NAME,name);v.put(MediaStore.MediaColumns.MIME_TYPE,"application/zip");v.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/Camera2Lab");v.put(MediaStore.MediaColumns.IS_PENDING,1);
        Uri uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,v);if(uri==null)throw new IOException("MediaStore non disponibile");
        try{try(OutputStream out=resolver.openOutputStream(uri,"w")){if(out==null)throw new IOException("Impossibile aprire ZIP");try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(out,128*1024))){zip.setLevel(1);add(zip,dir,dir);}}
            ContentValues done=new ContentValues();done.put(MediaStore.MediaColumns.IS_PENDING,0);if(resolver.update(uri,done,null,null)<1)throw new IOException("Pubblicazione ZIP fallita");return uri;
        }catch(IOException|RuntimeException e){resolver.delete(uri,null,null);throw e;}
    }
    private static void add(ZipOutputStream z,File root,File file)throws IOException{
        if(file.isDirectory()){File[] children=file.listFiles();if(children==null)throw new IOException("Cartella illeggibile");Arrays.sort(children,Comparator.comparing(File::getName));for(File f:children)add(z,root,f);return;}
        z.putNextEntry(new ZipEntry(root.toPath().relativize(file.toPath()).toString().replace(File.separatorChar,'/')));try(InputStream in=new BufferedInputStream(new FileInputStream(file))){byte[] b=new byte[128*1024];int n;while((n=in.read(b))!=-1)z.write(b,0,n);}z.closeEntry();
    }
    static void delete(File f){if(f.isDirectory()){File[] a=f.listFiles();if(a!=null)for(File x:a)delete(x);}f.delete();}
}
