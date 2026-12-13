package com.telefonhooshmand.app.updates;

import java.util.List;

public final class ReleasePolicy {
    private ReleasePolicy(){}
    public static final class Candidate<T> {
        public final T value;
        public final String channel;
        public final int code,min,rollout;
        public Candidate(T value,String channel,int code,int min,int rollout){
            this.value=value;this.channel=channel;this.code=code;this.min=min;this.rollout=rollout;
        }
    }
    public static int bucket(String installId){return ((installId.hashCode()%100)+100)%100;}
    public static boolean validSha256(String value){return value!=null&&value.matches("[0-9a-fA-F]{64}");}
    public static <T> T choose(List<Candidate<T>> rows,boolean beta,int installed,int bucket){
        if(bucket<0||bucket>99)throw new IllegalArgumentException("bucket");
        for(String channel:beta?new String[]{"beta","stable"}:new String[]{"stable"}){
            Candidate<T> best=null;
            for(Candidate<T> r:rows){
                if(!channel.equals(r.channel)||r.code<=installed||r.min<1||r.min>r.code||r.rollout<0||r.rollout>100)continue;
                if(bucket>=r.rollout&&installed>=r.min)continue;
                if(best==null||r.code>best.code)best=r;
            }
            if(best!=null)return best.value;
        }
        return null;
    }
}
