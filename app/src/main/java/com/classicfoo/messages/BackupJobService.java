package com.classicfoo.messages;
import android.app.job.*;
import java.util.concurrent.*;
public final class BackupJobService extends JobService {
    private final ExecutorService executor=Executors.newSingleThreadExecutor();
    private final ConcurrentHashMap<JobParameters,FutureTask<Void>> tasks=new ConcurrentHashMap<>();
    @Override public boolean onStartJob(JobParameters params){
        FutureTask<Void> task=new FutureTask<>(()->{
            boolean retry=false;try{BackupSync.sync(getApplicationContext());}catch(Exception ignored){retry=BackupSync.enabled(getApplicationContext());}
            if(tasks.remove(params)!=null)jobFinished(params,retry);
            return null;
        });
        tasks.put(params,task);executor.execute(task);return true;
    }
    @Override public boolean onStopJob(JobParameters params){FutureTask<Void> task=tasks.remove(params);if(task!=null)task.cancel(true);return BackupSync.enabled(getApplicationContext());}
    @Override public void onDestroy(){executor.shutdownNow();tasks.clear();super.onDestroy();}
}
