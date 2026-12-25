package com.buddyapps.aievolutionengine;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

public class EpisodicMemory {
    private final File file;
    public EpisodicMemory(File file){ this.file=file; }
    public synchronized JSONObject load() throws Exception {
        if(!file.exists()) return new JSONObject().put("episodes", new JSONArray()).put("lessons", new JSONArray());
        return new JSONObject(readAll(file));
    }
    public synchronized void record(String situation,String decision,String outcome,boolean success,double confidence) throws Exception {
        JSONObject d = load();
        JSONArray eps = d.optJSONArray("episodes"); if(eps==null){eps=new JSONArray(); d.put("episodes",eps);} 
        JSONObject ep = new JSONObject();
        ep.put("ts", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).format(new Date()));
        ep.put("situation", situation); ep.put("decision", decision); ep.put("outcome", outcome);
        ep.put("success", success); ep.put("confidence", confidence);
        eps.put(ep);
        while(eps.length()>500) eps.remove(0);
        writeAll(file, d.toString(2));
    }
    private static String readAll(File f) throws Exception { ByteArrayOutputStream bos=new ByteArrayOutputStream(); try(FileInputStream fis=new FileInputStream(f)){byte[]b=new byte[8192];int r;while((r=fis.read(b))>=0)bos.write(b,0,r);} return bos.toString("UTF-8"); }
    private static void writeAll(File f, String s) throws Exception { try(FileOutputStream fos=new FileOutputStream(f)){ fos.write(s.getBytes(StandardCharsets.UTF_8)); } }
}
