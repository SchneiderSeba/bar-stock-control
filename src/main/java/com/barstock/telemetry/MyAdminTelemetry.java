package com.barstock.telemetry;

import org.springframework.stereotype.Component;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/** Only fixed operational aggregates. No database access, outbound traffic, request bodies or arbitrary labels. */
@Component
public final class MyAdminTelemetry {
    private static final Set<String> ROUTES=Set.of("GET /api/health","POST /api/auth/login",
        "GET /api/purchase-orders","POST /api/purchase-orders","GET /api/purchase-orders/{id}",
        "POST /api/purchase-orders/{id}/send","POST /api/purchase-orders/{id}/delivery-status");
    private static final Set<String> EVENTS=Set.of("orders_created","orders_sent","orders_failed","orders_delivered");
    private static final long[] BINS={1,5,10,20,50,100,200,500,1000,2000,5000,10000,30000,60000,120000,300000,600000,3600000};
    private static final long BUCKET_NANOS=10_000_000_000L;
    private final Config config;
    @org.springframework.beans.factory.annotation.Autowired(required=false) private com.barstock.demo.WorkspaceDataSource database;
    private final LongSupplier nanoTime;
    private final String instance=UUID.randomUUID().toString();
    private final Counts total=new Counts();
    private final Map<String,Counts> routeCounts=new TreeMap<>();
    private final Map<String,Long> events=new HashMap<>();
    private final TreeMap<Long,Bucket> buckets=new TreeMap<>();
    private String emailService="unknown";private Long emailSeen=null;

    record Config(byte[] tokenHash,String environment,String version,String commit,int interval) {
        static Config parse(Map<String,String> env) {
            if(!"true".equals(env.get("MYADMIN_TELEMETRY_ENABLED")))return null;
            try {
                String token=env.getOrDefault("MYADMIN_TELEMETRY_READ_TOKEN","");
                String version=env.getOrDefault("MYADMIN_TELEMETRY_VERSION","unknown");
                String commit=env.getOrDefault("RAILWAY_GIT_COMMIT_SHA","unknown");
                String environment=env.getOrDefault("MYADMIN_TELEMETRY_ENVIRONMENT","production");
                int interval=Integer.parseInt(env.getOrDefault("MYADMIN_TELEMETRY_LATENCY_WINDOW_SECONDS","60"));
                if(token.equals(env.get("BARSTOCK_PO_MAIL_TOKEN"))||!Pattern.matches("[A-Za-z0-9_-]{32,256}",token)||!environment.matches("production|test|development")||
                    interval<30||interval>3600)return null;
                if(!version.matches("[A-Za-z0-9][A-Za-z0-9._+-]{0,63}"))version="unknown";
                if(!commit.matches("[0-9a-f]{7,64}"))commit="unknown";
                return new Config(hash("Bearer "+token),environment,version,commit,interval);
            } catch(RuntimeException ignored){return null;}
        }
    }
    private static byte[] hash(String data){
        try{return MessageDigest.getInstance("SHA-256").digest(data.getBytes(StandardCharsets.UTF_8));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    @org.springframework.beans.factory.annotation.Autowired
    public MyAdminTelemetry(){this(Config.parse(System.getenv()),System::nanoTime);}
    MyAdminTelemetry(Config config,LongSupplier nanoTime){this.config=config;this.nanoTime=nanoTime;}
    public boolean enabled(){return config!=null;}
    boolean authorized(String header){
        return config!=null&&header!=null&&header.length()<=263&&MessageDigest.isEqual(config.tokenHash,hash(header));
    }
    public void request(String route,int status,long elapsedNanos) {
        if(config==null)return;
        synchronized(this) {
            total.add(status);
            long now=nanoTime.getAsLong(),key=Math.floorDiv(now,BUCKET_NANOS);
            // Bound memory to at most 361 ten-second buckets, prune only on new observations.
            buckets.headMap(Math.floorDiv(now-config.interval*1_000_000_000L,BUCKET_NANOS),false).clear();
            var bucket=buckets.computeIfAbsent(key,k->new Bucket());bucket.total.add(elapsedNanos);
            if(ROUTES.contains(route)){
                routeCounts.computeIfAbsent(route,k->new Counts()).add(status);
                bucket.routes.computeIfAbsent(route,k->new Histogram()).add(elapsedNanos);
            }
        }
    }
    public void event(String metric) {
        if(config==null||!EVENTS.contains(metric))return;
        synchronized(this){events.merge(metric,1L,Long::sum);}
    }
    public void emailService(String state) {
        if(config==null||!Set.of("up","down","unknown").contains(state))return;
        synchronized(this){emailService=state;emailSeen=nanoTime.getAsLong();}
    }
    /** Reading never resets or changes counters/buckets; only traffic produces observations. */
    synchronized Map<String,Object> snapshot() {
        long now=nanoTime.getAsLong(),cutoff=now-config.interval*1_000_000_000L;
        var hist=new Histogram();var routeHist=new TreeMap<String,Histogram>();
        for(var bucket:buckets.tailMap(Math.floorDiv(cutoff,BUCKET_NANOS),true).values()){
            hist.merge(bucket.total);
            bucket.routes.forEach((route,h)->routeHist.computeIfAbsent(route,k->new Histogram()).merge(h));
        }
        var metrics=total.metrics();
        EVENTS.forEach(metric->metrics.put(metric,events.getOrDefault(metric,0L)));
        metrics.put("uptime_seconds",ManagementFactory.getRuntimeMXBean().getUptime()/1000);
        metrics.put("memory_bytes",ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed());
        metrics.put("threads",ManagementFactory.getThreadMXBean().getThreadCount());
        if(database!=null)try{metrics.putAll(database.livePoolMetrics());}catch(RuntimeException ignored){/* omit unavailable gauges */}
        if(hist.reportable()){metrics.put("latency_p50_ms",hist.percentile(.5));metrics.put("latency_p95_ms",hist.percentile(.95));metrics.put("latency_p99_ms",hist.percentile(.99));}
        var routes=routeHist.entrySet().stream().filter(entry->entry.getValue().reportable()).map(entry->entry.getValue().route(entry.getKey(),routeCounts.get(entry.getKey()))).toList();
        return Map.ofEntries(Map.entry("schema_version",1),Map.entry("batch_id",UUID.randomUUID().toString()),
            Map.entry("instance_id",instance),Map.entry("counter_mode","cumulative"),Map.entry("captured_at",Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS).toString()),
            Map.entry("application","barstock"),Map.entry("service","backend"),Map.entry("environment",config.environment),
            Map.entry("version",config.version),Map.entry("commit",config.commit),Map.entry("interval_seconds",config.interval),
            Map.entry("metrics",metrics),Map.entry("dependencies",Map.of("email_service",emailSeen!=null&&emailSeen>=cutoff?emailService:"unknown","db","unknown")),
            Map.entry("routes",routes));
    }
    private static final class Bucket {
        final Histogram total=new Histogram();final Map<String,Histogram> routes=new TreeMap<>();
    }
    private static final class Counts {
        long count,errors4,errors5;
        void add(int status){count++;if(status>=500)errors5++;else if(status>=400)errors4++;}
        Map<String,Number> metrics(){
            var out=new TreeMap<String,Number>();out.put("requests_total",count);out.put("errors_total",errors4+errors5);
            out.put("requests_4xx",errors4);out.put("requests_5xx",errors5);return out;
        }
    }
    private static final class Histogram {
        long count;final long[] bins=new long[BINS.length];
        void add(long nanos){
            count++;long millis=Math.max(1,(Math.max(0,nanos)+999999)/1000000);
            int i=0;while(i<BINS.length-1&&millis>BINS[i])i++;bins[i]++;
        }
        void merge(Histogram other){count+=other.count;for(int i=0;i<bins.length;i++)bins[i]+=other.bins[i];}
        boolean reportable(){return count>0&&percentile(.99)<=600000;}
        long percentile(double quantile){
            long rank=(long)Math.ceil(count*quantile),sum=0;for(int i=0;i<bins.length;i++){sum+=bins[i];if(sum>=rank)return BINS[i];}
            return BINS[BINS.length-1];
        }
        Map<String,Object> route(String name,Counts cumulative){return Map.of("route",name,"requests",cumulative.count,
            "errors",cumulative.errors4+cumulative.errors5,"p50_ms",percentile(.5),"p95_ms",percentile(.95),"p99_ms",percentile(.99));}
    }
}
