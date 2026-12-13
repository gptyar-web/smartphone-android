package com.telefonhooshmand.app.utils;
import java.util.concurrent.*;
/** Bounded activity-owned worker pool; pending work is cancelled at destruction. */
public final class ActivityWorkers implements AutoCloseable {
    private final ExecutorService pool=new ThreadPoolExecutor(4,4,0,TimeUnit.SECONDS,
        new ArrayBlockingQueue<>(64),new ThreadPoolExecutor.AbortPolicy());
    public boolean submit(Runnable work){
        try{pool.execute(work);return true;}catch(RejectedExecutionException e){return false;}
    }
    @Override public void close(){pool.shutdownNow();}
}
