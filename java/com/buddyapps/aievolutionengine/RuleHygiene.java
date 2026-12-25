package com.buddyapps.aievolutionengine;
import java.util.*;

public class RuleHygiene {
    public static List<String> prune(List<String> rules, int maxPerDomain) {
        LinkedHashMap<String,String> seen = new LinkedHashMap<>();
        for(String r: rules){
            if(r==null) continue;
            String n=r.trim().replaceAll("\\s+"," ").toLowerCase(Locale.US);
            if(n.length()<10) continue;
            String sig=n.replaceAll("[0-9]+","<n>");
            if(!seen.containsKey(sig)) seen.put(sig,r.trim());
        }
        ArrayList<String> out=new ArrayList<>();
        HashMap<String,Integer> counts=new HashMap<>();
        ArrayList<String> vals=new ArrayList<>(seen.values());
        for(int i=vals.size()-1;i>=0;i--){
            String r=vals.get(i); String d=domain(r); int c=counts.getOrDefault(d,0);
            if(c<maxPerDomain){ out.add(0,r); counts.put(d,c+1); }
        }
        return out;
    }
    private static String domain(String r){
        String l=r.toLowerCase(Locale.US);
        if(l.contains("axiom")||l.contains("mentor")||l.contains("tobias")) return "core";
        if(l.contains("human")||l.contains("empathy")||l.contains("wellbeing")||l.contains("dignity")||l.contains("clarity")||l.contains("honest")||l.contains("harm")) return "human";
        if(l.contains("verify")||l.contains("safety")||l.contains("watchdog")) return "safety";
        if(l.contains("learn")||l.contains("episode")||l.contains("confidence")) return "learning";
        if(l.contains("numa")||l.contains("ring buffer")||l.contains("latency")||l.contains("ipc")) return "engineering";
        return "other";
    }
}
