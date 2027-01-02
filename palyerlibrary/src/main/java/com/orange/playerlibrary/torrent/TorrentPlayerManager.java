package com.orange.playerlibrary.torrent;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;

import org.libtorrent4j.AlertListener;
import org.libtorrent4j.LibTorrent;
import org.libtorrent4j.SessionManager;
import org.libtorrent4j.TorrentHandle;
import org.libtorrent4j.TorrentInfo;
import org.libtorrent4j.Sha1Hash;
import org.libtorrent4j.alerts.AddTorrentAlert;
import org.libtorrent4j.alerts.Alert;
import org.libtorrent4j.alerts.PieceFinishedAlert;
import org.libtorrent4j.alerts.TorrentFinishedAlert;

import java.io.File;
import java.util.HashSet;
import java.util.concurrent.ConcurrentLinkedQueue;

public class TorrentPlayerManager implements AlertListener {

    private static final String TAG = "TorrentPlayerManager";

    private static TorrentPlayerManager sInstance;

    private final Context mContext;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    private SessionManager mSession;
    private LocalHttpProxy mHttpProxy;
    private PowerManager.WakeLock mWakeLock;

    private boolean mInited;
    private boolean mServiceStarted = false;  // 标记前台服务是否已启动

    private TorrentCallback mCallback;

    private volatile String mPendingFileName;
    private volatile long mPendingFileSize;
    private volatile boolean mReadyNotified;
    private volatile int mTargetFileIndex = -1;  // 目标文件索引
    /** 当前目标 torrent 的 infoHash（用于匹配 StateUpdateAlert 里的状态） */
    private volatile org.libtorrent4j.Sha1Hash mTargetInfoHash;
    /** 已请求 readPiece 等待落盘确认的 firstPiece（-1 表示无） */
    private volatile int mPendingReadyPiece = -1;
    private volatile boolean mLoggedFlags;
    /** 纯 Java 缓存的 torrent 文件信息：alert handle 会被释放，需要的数据提前拷出来 */
    private volatile int mCachedPieceLength;
    private volatile long[] mCachedFileSizes;
    private volatile String[] mCachedFileNames;
    /** 目标文件在 torrent 内的起始字节偏移（本地代理做「未下载片等待」用） */
    private volatile long mTargetFileOffset;
    /** torrent 总 piece 数与已完成 piece 位图（纯 Java 拷贝，供代理线程按需等待） */
    private volatile int mPieceCount;
    private volatile boolean[] mPieceAvailability;
    /** 代理线程上报的「播放器正在阻塞等待」的 piece 队列，由 alert 线程消费 */
    private final ConcurrentLinkedQueue<Integer> mUrgentPieces = new ConcurrentLinkedQueue<>();

    public interface TorrentCallback {
        void onReady(String proxyUrl, String fileName, long fileSize);

        void onBufferProgress(int bufferedPieces, int totalPieces, long bufferedBytes);

        void onDownloadProgress(int progress, long downloadSpeed, long uploadSpeed);

        void onError(String error);
        
        /**
         * 磁力链接元数据解析进度回调
         * @param elapsedSeconds 已经过的秒数
         * @param totalSeconds 总超时秒数
         */
        default void onMagnetResolving(int elapsedSeconds, int totalSeconds) {
            // 默认空实现
        }
        
        /**
         * 本地种子文件加载进度回调
         * @param elapsedSeconds 已经过的秒数
         * @param totalSeconds 总超时秒数
         */
        default void onTorrentLoading(int elapsedSeconds, int totalSeconds) {
            // 默认空实现
        }
    }

    private TorrentPlayerManager(Context context) {
        mContext = context.getApplicationContext();
    }

    public static synchronized TorrentPlayerManager getInstance(Context context) {
        if (sInstance == null) {
            sInstance = new TorrentPlayerManager(context);
        }
        return sInstance;
    }

    public synchronized boolean isAvailable() {
        return TorrentSupport.isJlibtorrentClassAvailable() && TorrentSupport.isJlibtorrentNativeAvailable();
    }

    public synchronized void initIfNeeded() {
        if (mInited) return;
        
        // 配置 DHT 引导节点
        Log.d(TAG, "init: configuring DHT bootstrap nodes...");
        try {
            org.libtorrent4j.SettingsPack sp = new org.libtorrent4j.SettingsPack();
            
            // 设置 DHT 引导节点（包含国内和国际节点）
            String dhtBootstrapNodes = 
                    // 国际节点
                    "dht.libtorrent.org:25401," +
                    "router.bittorrent.com:6881," +
                    "router.utorrent.com:6881," +
                    "dht.transmissionbt.com:6881," +
                    "dht.aelitis.com:6881," +
                    // 国内节点（部分可能不稳定，但可以尝试）
                    "dht.anacrolix.link:42069," +
                    "bt.byr.cn:6969," +
                    "tracker.gbitt.info:80";
            sp.setString(org.libtorrent4j.swig.settings_pack.string_types.dht_bootstrap_nodes.swigValue(), dhtBootstrapNodes);
            
            // 启用 DHT
            sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_dht.swigValue(), true);
            
            // 启用 LSD (Local Service Discovery) - 局域网发现
            sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_lsd.swigValue(), true);
            
            // 启用 UPnP 和 NAT-PMP - 自动端口映射
            sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_upnp.swigValue(), true);
            sp.setBoolean(org.libtorrent4j.swig.settings_pack.bool_types.enable_natpmp.swigValue(), true);

            // 每个 peer 的请求队列目标时长从默认 3s 降到 1s：
            // setPieceDeadline（time-critical，播放器要读文件尾 moov 时插队用）要求 peer 的
            // download_queue_time ≤ 2s 才肯发请求；默认 3s 时顺序下载把队列填满，插队请求永远轮不上。
            sp.setInteger(org.libtorrent4j.swig.settings_pack.int_types.request_queue_time.swigValue(), 1);
            Log.d(TAG, "init: request_queue_time=1s (for time-critical deadline pieces)");
            
            Log.d(TAG, "init: DHT bootstrap nodes configured: " + dhtBootstrapNodes);
            
            // 使用 SessionParams 包装 SettingsPack
            org.libtorrent4j.SessionParams params = new org.libtorrent4j.SessionParams(sp);
            
            mSession = new SessionManager(false);
            mSession.addListener(this);
            mSession.start(params);
            Log.d(TAG, "init: SessionManager started with params, isRunning=" + mSession.isRunning());
        } catch (Throwable t) {
            Log.w(TAG, "init: failed to configure DHT, using default settings", t);
            // 降级到默认配置
            mSession = new SessionManager();
            mSession.addListener(this);
            mSession.start();
            Log.d(TAG, "init: SessionManager started with defaults, isRunning=" + mSession.isRunning());
        }
        
        mInited = true;
        Log.d(TAG, "init: libtorrent=" + LibTorrent.version());
    }

    public void loadTorrent(File torrentFile, File saveDir, TorrentCallback callback) {
        Log.d(TAG, "loadTorrent() called with torrentFile=" + torrentFile + ", exists=" + torrentFile.exists());
        stop();  // 先清掉上一次种子任务的状态/代理/下载，避免串台
        mCallback = callback;

        if (!TorrentSupport.isJlibtorrentClassAvailable()) {
            Log.e(TAG, "loadTorrent: jlibtorrent class not available");
            notifyError(TorrentSupport.getJlibtorrentMissingReason());
            return;
        }

        Log.d(TAG, "loadTorrent: jlibtorrent class available, calling initIfNeeded()");
        try {
            initIfNeeded();
        } catch (Throwable t) {
            Log.e(TAG, "loadTorrent: initIfNeeded() failed", t);
            notifyError("init jlibtorrent failed: " + t.getMessage());
            return;
        }

        Log.d(TAG, "loadTorrent: initIfNeeded() success, creating thread...");
        new Thread(() -> {
            // 启动进度更新线程（显示加载进度）
            final int TIMEOUT_SECONDS = 10;
            final long startTime = System.currentTimeMillis();
            final Thread progressThread = new Thread(() -> {
                try {
                    while (true) {
                        Thread.sleep(1000); // 每秒更新一次
                        long elapsed = (System.currentTimeMillis() - startTime) / 1000;
                        if (elapsed >= TIMEOUT_SECONDS) {
                            break;
                        }
                        // 通知加载进度
                        final int elapsedSeconds = (int) elapsed;
                        mMainHandler.post(() -> {
                            if (mCallback != null) {
                                mCallback.onTorrentLoading(elapsedSeconds, TIMEOUT_SECONDS);
                            }
                        });
                    }
                } catch (InterruptedException e) {
                    // 线程被中断，正常退出
                }
            });
            progressThread.start();
            
            try {
                Log.d(TAG, "loadTorrent: thread started");
                if (!saveDir.exists()) {
                    saveDir.mkdirs();
                    Log.d(TAG, "loadTorrent: created saveDir=" + saveDir);
                }
                
                Log.d(TAG, "loadTorrent: creating TorrentInfo from file...");
                TorrentInfo torrentInfo = new TorrentInfo(torrentFile);
                Log.d(TAG, "loadTorrent: TorrentInfo created, name=" + torrentInfo.name() + ", numFiles=" + torrentInfo.numFiles());
                cacheTorrentInfo(torrentInfo);

                int fileIndex = getLargestFileIndex(torrentInfo);
                String filePath = torrentInfo.files().filePath(fileIndex);  // 使用 filePath 获取完整路径（如 BDMV/STREAM/00001.m2ts）
                String fileName = torrentInfo.files().fileName(fileIndex);  // 文件名（如 00001.m2ts）
                long fileSize = torrentInfo.files().fileSize(fileIndex);
                Log.d(TAG, "loadTorrent: largest file index=" + fileIndex + ", path=" + filePath + ", name=" + fileName + ", size=" + fileSize);

                mPendingFileName = filePath;  // 使用完整路径而不是文件名
                mPendingFileSize = fileSize;
                mTargetInfoHash = torrentInfo.infoHash();
                mTargetFileIndex = fileIndex;
                mTargetFileOffset = computeFileOffset(torrentInfo, fileIndex);
                mPieceCount = torrentInfo.numPieces();
                cleanupOldCache(saveDir, rootNameOf(filePath));

                // jlibtorrent 1.2.x: download() returns void; TorrentHandle is delivered via AddTorrentAlert
                // add-time 就带 SEQUENTIAL_DOWNLOAD 和文件优先级：等 AddTorrentAlert 再设的话
                // 初始 picker 已经随机挑了一批 piece（也会把字幕/封面等忽略文件拉下来）
                Log.d(TAG, "loadTorrent: calling mSession.download()...");
                mSession.download(torrentInfo, saveDir, null,
                        buildPriorities(torrentInfo, fileIndex), null,
                        org.libtorrent4j.TorrentFlags.SEQUENTIAL_DOWNLOAD);
                Log.d(TAG, "loadTorrent: mSession.download() returned");
                
                // 检查 session 状态
                Log.d(TAG, "loadTorrent: session isRunning=" + mSession.isRunning() + ", isPaused=" + mSession.isPaused());
                
                // 等待 torrent handle 可用（最多 10 秒）
                org.libtorrent4j.TorrentHandle handle = null;
                org.libtorrent4j.Sha1Hash infoHash = torrentInfo.infoHash();
                Log.d(TAG, "loadTorrent: waiting for torrent handle with infoHash=" + infoHash);
                
                for (int i = 0; i < TIMEOUT_SECONDS * 2; i++) { // 每 500ms 检查一次，最多 10 秒
                    try {
                        Thread.sleep(500);
                    } catch (InterruptedException e) {
                        Log.w(TAG, "loadTorrent: sleep interrupted", e);
                        break;
                    }
                    
                    handle = mSession.find(infoHash);
                    if (handle != null && handle.isValid()) {
                        Log.d(TAG, "loadTorrent: found torrent handle after " + (i * 500) + "ms");
                        break;
                    }
                }
                
                // 停止进度更新线程
                progressThread.interrupt();
                
                // 检查是否成功获取到 torrent handle
                if (handle == null || !handle.isValid()) {
                    Log.e(TAG, "loadTorrent: failed to get torrent handle within " + TIMEOUT_SECONDS + " seconds");
                    notifyError("加载种子超时，无法获取文件信息");
                    return;
                }
                
                Log.d(TAG, "loadTorrent: torrent handle is valid, processing...");

                // 添加公共 tracker 到 torrent（国际 + 国内）
                // 这些 tracker 可以帮助快速找到 peers
                String[] publicTrackers = {
                    // 国际 tracker（稳定性好）
                    "udp://tracker.opentrackr.org:1337/announce",
                    "udp://open.tracker.cl:1337/announce",
                    "udp://tracker.openbittorrent.com:6969/announce",
                    "udp://tracker.torrent.eu.org:451/announce",
                    "udp://open.stealth.si:80/announce",
                    "udp://tracker.tiny-vps.com:6969/announce",
                    "udp://tracker.moeking.me:6969/announce",
                    "udp://explodie.org:6969/announce",
                    "udp://tracker1.bt.moack.co.kr:80/announce",
                    "udp://tracker.theoks.net:6969/announce",
                    "http://tracker.openbittorrent.com:80/announce",
                    "udp://opentracker.i2p.rocks:6969/announce",
                    // 国内 tracker（可能被墙，但国内用户连接快）
                    "http://tracker.gbitt.info:80/announce",
                    "http://tracker.bt4g.com:2095/announce",
                    "http://t.nyaatracker.com:80/announce",
                    "http://open.acgnxtracker.com:80/announce",
                    "udp://tracker.btzoo.eu:80/announce",
                    "http://share.camoe.cn:8080/announce"
                };
                
                int addedCount = 0;
                for (String trackerUrl : publicTrackers) {
                    try {
                        handle.addTracker(new org.libtorrent4j.AnnounceEntry(trackerUrl));
                        addedCount++;
                    } catch (Exception e) {
                        Log.w(TAG, "loadTorrent: failed to add tracker " + trackerUrl, e);
                    }
                }
                Log.d(TAG, "loadTorrent: added " + addedCount + " public trackers to torrent");
                
                // 强制重新 announce 到所有 tracker
                handle.forceReannounce();
                Log.d(TAG, "loadTorrent: forced reannounce to all trackers");

                // 顺序下载/文件优先级/代理/进度都在 AddTorrentAlert 回调里统一处理，
                // 这里不再重复 startHttpProxy（否则会把回调刚起的代理停掉换端口，
                // 若 onReady 已经发出旧端口 URL 会直接 Connection refused）

            } catch (Throwable t) {
                Log.e(TAG, "loadTorrent failed", t);
                notifyError("loadTorrent failed: " + t.getMessage());
            }
        }).start();
        Log.d(TAG, "loadTorrent: thread.start() called");
    }

    public void loadMagnet(String magnetUri, File saveDir, TorrentCallback callback) {
        Log.d(TAG, "loadMagnet: uri=" + magnetUri + ", saveDir=" + saveDir);
        stop();  // 先清掉上一次种子任务的状态/代理/下载，避免串台
        mCallback = callback;

        if (!TorrentSupport.isJlibtorrentClassAvailable()) {
            Log.e(TAG, "loadMagnet: jlibtorrent classes not available");
            notifyError(TorrentSupport.getJlibtorrentMissingReason());
            return;
        }

        try {
            initIfNeeded();
            Log.d(TAG, "loadMagnet: initIfNeeded done");
        } catch (Throwable t) {
            Log.e(TAG, "loadMagnet: init failed", t);
            notifyError("init jlibtorrent failed: " + t.getMessage());
            return;
        }

        new Thread(() -> {
            // 启动前台服务防止进程被杀死
            startForegroundService();
            
            // 获取 WakeLock 防止系统杀死进程
            acquireWakeLock();
            
            try {
                Log.d(TAG, "loadMagnet: starting fetchMagnet thread");
                if (!saveDir.exists()) saveDir.mkdirs();

                // 添加公共 tracker 服务器到磁力链接（包含国内和国际 tracker）
                // 这些 tracker 可以帮助快速找到 peers
                String enhancedMagnetUri = magnetUri;
                if (!magnetUri.contains("&tr=")) {
                    // 添加多个公共 tracker（国际 + 国内）
                    enhancedMagnetUri = magnetUri +
                            // 国际 tracker（稳定性好）
                            "&tr=udp://tracker.opentrackr.org:1337/announce" +
                            "&tr=udp://open.tracker.cl:1337/announce" +
                            "&tr=udp://tracker.openbittorrent.com:6969/announce" +
                            "&tr=udp://tracker.torrent.eu.org:451/announce" +
                            "&tr=udp://open.stealth.si:80/announce" +
                            "&tr=udp://tracker.tiny-vps.com:6969/announce" +
                            "&tr=udp://tracker.moeking.me:6969/announce" +
                            "&tr=udp://explodie.org:6969/announce" +
                            "&tr=udp://tracker1.bt.moack.co.kr:80/announce" +
                            "&tr=udp://tracker.theoks.net:6969/announce" +
                            "&tr=http://tracker.openbittorrent.com:80/announce" +
                            "&tr=udp://opentracker.i2p.rocks:6969/announce" +
                            // 国内 tracker（可能被墙，但国内用户连接快）
                            "&tr=http://tracker.gbitt.info:80/announce" +
                            "&tr=http://tracker.bt4g.com:2095/announce" +
                            "&tr=http://t.nyaatracker.com:80/announce" +
                            "&tr=http://open.acgnxtracker.com:80/announce" +
                            "&tr=udp://tracker.btzoo.eu:80/announce" +
                            "&tr=http://share.camoe.cn:8080/announce";
                    Log.d(TAG, "loadMagnet: added public trackers (including CN trackers) to magnet URI");
                }

                // 启动进度更新线程
                // 冷 DHT 的首连可能要几十秒甚至更久：单次 60s，超时后自动再试一次（共 120s）
                final int ATTEMPT_TIMEOUT_SECONDS = 60;
                final int ATTEMPTS = 2;
                final int TIMEOUT_SECONDS = ATTEMPT_TIMEOUT_SECONDS * ATTEMPTS;
                final long startTime = System.currentTimeMillis();
                final Thread progressThread = new Thread(() -> {
                    try {
                        while (true) {
                            Thread.sleep(1000); // 每秒更新一次
                            long elapsed = (System.currentTimeMillis() - startTime) / 1000;
                            if (elapsed >= TIMEOUT_SECONDS) {
                                break;
                            }
                            // 通知进度
                            final int elapsedSeconds = (int) elapsed;
                            mMainHandler.post(() -> {
                                if (mCallback != null) {
                                    mCallback.onMagnetResolving(elapsedSeconds, TIMEOUT_SECONDS);
                                }
                            });
                        }
                    } catch (InterruptedException e) {
                        // 线程被中断，正常退出
                    }
                });
                progressThread.start();

                // jlibtorrent 1.2.0.x signature: fetchMagnet(String uri, int timeout, File saveDir)
                Log.d(TAG, "loadMagnet: calling fetchMagnet (up to " + ATTEMPTS + " x "
                        + ATTEMPT_TIMEOUT_SECONDS + "s)...");
                byte[] data = null;
                for (int attempt = 1; attempt <= ATTEMPTS && data == null; attempt++) {
                    data = mSession.fetchMagnet(enhancedMagnetUri, ATTEMPT_TIMEOUT_SECONDS, saveDir);
                    Log.d(TAG, "loadMagnet: fetchMagnet attempt " + attempt + " returned, data="
                            + (data != null ? data.length + " bytes" : "null"));
                }
                
                // 停止进度更新线程
                progressThread.interrupt();
                
                Log.d(TAG, "loadMagnet: fetchMagnet returned, data=" + (data != null ? data.length + " bytes" : "null"));
                
                if (data == null) {
                    Log.e(TAG, "loadMagnet: magnet metadata fetch timeout or failed");
                    notifyError("磁力链接解析超时，请检查网络后重试");
                    return;
                }
                
                TorrentInfo torrentInfo = new TorrentInfo(data);
                Log.d(TAG, "loadMagnet: torrentInfo created, name=" + torrentInfo.name());
                cacheTorrentInfo(torrentInfo);

                int fileIndex = getLargestFileIndex(torrentInfo);
                String filePath = torrentInfo.files().filePath(fileIndex);  // 使用 filePath 获取完整路径（如 BDMV/STREAM/00001.m2ts）
                String fileName = torrentInfo.files().fileName(fileIndex);  // 文件名（如 00001.m2ts）
                long fileSize = torrentInfo.files().fileSize(fileIndex);

                mPendingFileName = filePath;  // 使用完整路径而不是文件名
                mPendingFileSize = fileSize;
                mTargetInfoHash = torrentInfo.infoHash();
                mTargetFileIndex = fileIndex;
                mTargetFileOffset = computeFileOffset(torrentInfo, fileIndex);
                mPieceCount = torrentInfo.numPieces();
                cleanupOldCache(saveDir, rootNameOf(filePath));
                Log.d(TAG, "loadMagnet: largest file index=" + fileIndex + ", path=" + filePath + ", name=" + fileName + ", size=" + fileSize);

                // jlibtorrent 1.2.x: download() returns void; TorrentHandle is delivered via AddTorrentAlert
                // add-time 带上顺序下载与目标文件优先级（等 AddTorrentAlert 再设的话初始就乱拉了）
                mSession.download(torrentInfo, saveDir, null,
                        buildPriorities(torrentInfo, fileIndex), null,
                        org.libtorrent4j.TorrentFlags.SEQUENTIAL_DOWNLOAD);
                Log.d(TAG, "loadMagnet: download() called, waiting for AddTorrentAlert...");

                // Wait for AddTorrentAlert to start proxy & notifyReady

            } catch (Throwable t) {
                Log.e(TAG, "loadMagnet failed", t);
                notifyError("loadMagnet failed: " + t.getMessage());
            } finally {
                // 释放 WakeLock
                releaseWakeLock();
            }
        }).start();
    }

    public synchronized void stop() {
        if (mHttpProxy != null) {
            mHttpProxy.stop();
            mHttpProxy = null;
        }
        // 从 session 移除当前 torrent，停止下载/上传（只停 proxy 的话 torrent 还在后台跑）
        if (mSession != null && mTargetInfoHash != null) {
            try {
                TorrentHandle handle = mSession.find(mTargetInfoHash);
                if (handle != null && handle.isValid()) {
                    mSession.remove(handle);
                    Log.d(TAG, "stop: removed torrent " + mTargetInfoHash.toHex());
                }
            } catch (Throwable t) {
                Log.w(TAG, "stop: remove torrent failed", t);
            }
        }
        mTargetInfoHash = null;
        mPendingReadyPiece = -1;
        mReadyNotified = false;
        mLoggedFlags = false;
        mUrgentPieces.clear();
        mCallback = null;
        mTargetFileIndex = -1;
        mTargetFileOffset = 0;
        mPieceCount = 0;
        mPieceAvailability = null;
        mCachedPieceLength = 0;
        mCachedFileSizes = null;
        mCachedFileNames = null;

        // 释放 WakeLock
        releaseWakeLock();

        // 停止前台服务
        stopForegroundService();
    }

    private void startHttpProxy(TorrentHandle handle, String fileName) {
        if (mHttpProxy != null) {
            mHttpProxy.stop();
        }
        mHttpProxy = new LocalHttpProxy(handle, fileName, mTargetFileOffset,
                mCachedPieceLength, new LocalHttpProxy.PieceAvailability() {
                    @Override
                    public boolean isPieceAvailable(int pieceIndex) {
                        return TorrentPlayerManager.this.isPieceAvailable(pieceIndex);
                    }

                    @Override
                    public void onPieceNeeded(int pieceIndex) {
                        requestUrgentPiece(pieceIndex);
                    }
                });
        mHttpProxy.start();
        Log.d(TAG, "http proxy started: " + mHttpProxy.getPort());
    }

    /** 目标文件某 piece 是否已下载（由 alert 线程维护，代理线程只读，纯 Java 数组无 native 调用） */
    private boolean isPieceAvailable(int pieceIndex) {
        boolean[] bits = mPieceAvailability;
        return bits != null && pieceIndex >= 0 && pieceIndex < bits.length && bits[pieceIndex];
    }

    /** 代理线程：播放器正卡在这个还没下载的 piece 上（或本次 Range 开头会读到），请 alert 线程插队 */
    private void requestUrgentPiece(int pieceIndex) {
        if (pieceIndex < 0) {
            return;
        }
        mUrgentPieces.offer(pieceIndex);
    }

    /**
     * alert 线程消费代理上报的「播放器正在等」的 piece：setPieceDeadline(…, 0) 走
     * libtorrent 的 time-critical 通道（取消非关键请求、从最快的 peer 优先请求这些 block）。
     *
     * <p>顺序下载只解决「从头按序播」；mp4 的 moov 放在文件尾时，播放器起播前必须先读尾部，
     * 纯靠顺序游标得等整个文件下完。注意 session 里把 request_queue_time 调成了 1s（默认 3s）：
     * time-critical 的请求只在 peer 的 download_queue_time ≤ 2s 时才发得出去，默认设置下
     * 顺序下载会把每个 peer 的队列填到 ~3s，导致 time-critical 永远排不上（实测卡 70s）。
     * 试过用 piece 优先级插队（TOP_PRIORITY）不可靠：顺序模式下优先级 7 的 piece 只在
     * m_pieces 头部时才会被挑，而 m_pieces 按「稀有度×优先级」排序，peer 可用性一变就排到后面去了；
     * 把其他 piece 全设 IGNORE 又会因为停滞请求没有替补（等请求超时才重发）把吞吐打崩。</p>
     */
    private void processUrgentPieces() {
        if (mUrgentPieces.isEmpty() || mSession == null || mTargetInfoHash == null) {
            return;
        }
        TorrentHandle handle = null;
        HashSet<Integer> handled = new HashSet<>();
        Integer piece;
        while ((piece = mUrgentPieces.poll()) != null) {
            if (!handled.add(piece) || isPieceAvailable(piece)) {
                continue;
            }
            if (handle == null) {
                handle = mSession.find(mTargetInfoHash);
                if (handle == null || !handle.isValid()) {
                    return; // 下次状态更新代理还会再报
                }
            }
            try {
                handle.setPieceDeadline(piece, 0);
                Log.d(TAG, "urgent piece -> time-critical deadline: " + piece);
            } catch (Throwable t) {
                Log.w(TAG, "setPieceDeadline failed for piece " + piece, t);
            }
        }
    }

    /**
     * 把 TorrentInfo 里的文件/分片信息拷成纯 Java 数据。
     * alert 的 handle 只是指向 alert 内部成员的非拥有指针，alert 释放后就悬空，
     * 所以后续（跨 alert 的）计算只能用这份缓存，不能再去调 torrentFile()。
     */
    private void cacheTorrentInfo(TorrentInfo torrentInfo) {
        int numFiles = torrentInfo.numFiles();
        long[] sizes = new long[numFiles];
        String[] names = new String[numFiles];
        for (int i = 0; i < numFiles; i++) {
            sizes[i] = torrentInfo.files().fileSize(i);
            names[i] = torrentInfo.files().fileName(i);
        }
        mCachedPieceLength = torrentInfo.pieceLength();
        mCachedFileSizes = sizes;
        mCachedFileNames = names;
    }

    /** 目标文件在 torrent 字节流中的起始偏移（= 前面所有文件大小之和） */
    private long computeFileOffset(TorrentInfo torrentInfo, int fileIndex) {
        long offset = 0;
        for (int i = 0; i < fileIndex; i++) {
            offset += torrentInfo.files().fileSize(i);
        }
        return offset;
    }

    /**
     * 只下载目标文件：其余文件 IGNORE，目标文件给 SIX。
     * 不能用 TOP_PRIORITY(7)：libtorrent 顺序模式下优先级 7 的 piece 走的是
     * prio_sequential_pieces 分支，会在 m_pieces 里被 random_shuffle 后乱序下载，
     * 顺序下载就失效了（实测首 piece 到 73% 才下完）。6 会走正常的顺序游标。
     */
    private org.libtorrent4j.Priority[] buildPriorities(TorrentInfo torrentInfo, int fileIndex) {
        int numFiles = torrentInfo.numFiles();
        org.libtorrent4j.Priority[] priorities =
                new org.libtorrent4j.Priority[numFiles];
        for (int i = 0; i < numFiles; i++) {
            priorities[i] = i == fileIndex
                    ? org.libtorrent4j.Priority.SIX
                    : org.libtorrent4j.Priority.IGNORE;
        }
        return priorities;
    }

    /** 文件路径的根名（多文件种子即顶层目录名，单文件种子即文件名），用于缓存清理 */
    private static String rootNameOf(String filePath) {
        if (filePath == null) {
            return null;
        }
        int slash = filePath.indexOf('/');
        return slash > 0 ? filePath.substring(0, slash) : filePath;
    }

    /**
     * 只保留当前种子的缓存：saveDir 下其余条目全部删除，避免缓存只增不减。
     * 清理发生在 download 前（调用方已先 stop 上一种子）。
     */
    private void cleanupOldCache(File saveDir, String keepName) {
        if (saveDir == null || keepName == null || !saveDir.isDirectory()) {
            return;
        }
        File[] children = saveDir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (child.getName().equals(keepName)) {
                continue;
            }
            if (deleteRecursively(child)) {
                Log.d(TAG, "cleanupOldCache: removed " + child.getName());
            }
        }
    }

    private static boolean deleteRecursively(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteRecursively(child);
                }
            }
        }
        return file.delete();
    }

    private int getLargestFileIndex(TorrentInfo torrentInfo) {
        int largestIndex = 0;
        long largestSize = 0;
        int numFiles = torrentInfo.files().numFiles();
        for (int i = 0; i < numFiles; i++) {
            long size = torrentInfo.files().fileSize(i);
            if (size > largestSize) {
                largestSize = size;
                largestIndex = i;
            }
        }
        return largestIndex;
    }

    @Override
    public int[] types() {
        // 显式列出要订阅的 alert 类型。libtorrent4j 2.x 的语义：
        //  - 返回 null 只是注册成"通配" listener；空数组 new int[0] 是"订阅 0 种"（永远收不到任何 alert）
        //  - STATE_UPDATE 属于 special type（SessionManager.isSpecialType），不走通配分发，
        //    必须按类型显式订阅，否则收不到每秒的进度快照（StateUpdateAlert）
        return new int[] {
                org.libtorrent4j.alerts.AlertType.ADD_TORRENT.swig(),
                org.libtorrent4j.alerts.AlertType.PIECE_FINISHED.swig(),
                org.libtorrent4j.alerts.AlertType.READ_PIECE.swig(),
                org.libtorrent4j.alerts.AlertType.STATE_UPDATE.swig(),
                org.libtorrent4j.alerts.AlertType.TORRENT_FINISHED.swig(),
        };
    }

    @Override
    public void alert(Alert<?> alert) {
        String alertType = alert.getClass().getSimpleName();
        // Log all alerts for debugging
        if (!(alertType.equals("StateUpdateAlert") || alertType.equals("StatsAlert"))) {
            Log.d(TAG, "alert: " + alertType + " - " + alert.message());
        }

        if (alert instanceof org.libtorrent4j.alerts.StateUpdateAlert) {
            handleStateUpdate((org.libtorrent4j.alerts.StateUpdateAlert) alert);
            return;
        }

        if (alert instanceof org.libtorrent4j.alerts.ReadPieceAlert) {
            org.libtorrent4j.alerts.ReadPieceAlert rpa = (org.libtorrent4j.alerts.ReadPieceAlert) alert;
            if (!mReadyNotified && rpa.piece() == mPendingReadyPiece) {
                Log.d(TAG, "alert: ReadPieceAlert piece=" + rpa.piece()
                        + ", size=" + rpa.size() + ", error=" + rpa.error()
                        + " -> piece data on disk, notifying ready");
                notifyTorrentReady();
            }
            return;
        }

        if (alert instanceof AddTorrentAlert) {
            AddTorrentAlert a = (AddTorrentAlert) alert;
            try {
                Log.d(TAG, "alert: received AddTorrentAlert");
                if (mReadyNotified) {
                    return;
                }

                // libtorrent4j: use handle().infoHash() directly
                TorrentHandle handle = a.handle();
                if (handle == null || !handle.isValid()) {
                    Log.e(TAG, "alert: handle is null or invalid");
                    return;
                }

                // 不能把 alert.handle() 存到字段：它是非拥有指针（swigCMemOwn=false），
                // 指向 alert 内部成员，alert 释放后变成悬空引用（真机 SIGSEGV/SIGABRT）
                // 本回调内用局部 handle 即可；需要跨 alert 的数据用 cacheTorrentInfo 拷贝。

                // Get file info from torrent handle
                TorrentInfo torrentInfo = handle.torrentFile();
                if (torrentInfo != null) {
                    cacheTorrentInfo(torrentInfo);
                    int fileIndex = getLargestFileIndex(torrentInfo);
                    String filePath = torrentInfo.files().filePath(fileIndex);  // 使用 filePath 获取完整路径（如 BDMV/STREAM/00001.m2ts）
                    String fileName = torrentInfo.files().fileName(fileIndex);  // 文件名（如 00001.m2ts）
                    long fileSize = torrentInfo.files().fileSize(fileIndex);
                    mPendingFileName = filePath;  // 使用完整路径而不是文件名
                    mPendingFileSize = fileSize;
                    mTargetFileIndex = fileIndex;  // 保存目标文件索引
                    Log.d(TAG, "alert: largest file index=" + fileIndex + ", path=" + filePath + ", name=" + fileName + ", size=" + fileSize);

                    // 顺序下载/文件优先级已在 add-time 的 download(...) 参数里设置，这里不再重复设置
                    // （之前放在这里太晚：初始 picker 已随机拉过一批 piece）

                    // 启动 HTTP 代理，但不立即通知 ready
                    // 等待目标文件的第一个 piece 下载完成后再通知
                    startHttpProxy(handle, filePath);
                    Log.d(TAG, "alert: HTTP proxy started, waiting for first piece of target file...");
                }
            } catch (Throwable t) {
                Log.e(TAG, "alert: AddTorrentAlert handling failed", t);
                notifyError("AddTorrentAlert handling failed: " + t.getMessage());
            }
            return;
        }

        if (alert instanceof PieceFinishedAlert) {
            PieceFinishedAlert pieceAlert = (PieceFinishedAlert) alert;
            int pieceIndex = pieceAlert.pieceIndex();
            long[] fileSizes = mCachedFileSizes;
            int pieceLength = mCachedPieceLength;

            // 记下这个 piece 已下载，本地代理据此判断能不能放行读取
            boolean[] bits = mPieceAvailability;
            if (bits == null && mPieceCount > 0) {
                bits = new boolean[mPieceCount];
                mPieceAvailability = bits;
            }
            if (bits != null && pieceIndex >= 0 && pieceIndex < bits.length) {
                bits[pieceIndex] = true;
            }

            // 详细日志：每个 piece 下载完成。
            // 数据来自 cacheTorrentInfo() 的纯 Java 缓存 —— 不再调 mCurrentTorrent.torrentFile()：
            // AddTorrentAlert 的 handle 是非拥有指针，alert 释放后再用会 SIGSEGV/SIGABRT。
            if (fileSizes != null && pieceLength > 0) {
                try {
                    // 计算这个 piece 属于哪个文件
                    long pieceOffset = (long) pieceIndex * pieceLength;
                    long currentOffset = 0;
                    int fileIndex = -1;
                    for (int i = 0; i < fileSizes.length; i++) {
                        long fileSize = fileSizes[i];
                        if (pieceOffset >= currentOffset && pieceOffset < currentOffset + fileSize) {
                            fileIndex = i;
                            break;
                        }
                        currentOffset += fileSize;
                    }

                    if (fileIndex >= 0) {
                        String fileName = mCachedFileNames != null && fileIndex < mCachedFileNames.length
                                ? mCachedFileNames[fileIndex] : ("file[" + fileIndex + "]");
                        Log.d(TAG, "alert: piece " + pieceIndex + " downloaded, belongs to file[" + fileIndex + "]: " + fileName);

                        // 如果是目标文件的 piece，额外标记
                        if (fileIndex == mTargetFileIndex) {
                            Log.d(TAG, "alert: ★★★ TARGET FILE piece downloaded! piece=" + pieceIndex + " ★★★");
                        }
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "alert: failed to identify piece file", t);
                }
            }

            // 检查是否是目标文件的第一个 piece（用于触发 onReady）
            if (!mReadyNotified && mTargetFileIndex >= 0
                    && fileSizes != null && pieceLength > 0
                    && mTargetFileIndex < fileSizes.length) {
                try {
                    // 获取目标文件的起始 piece 索引
                    long fileOffset = 0;
                    for (int i = 0; i < mTargetFileIndex; i++) {
                        fileOffset += fileSizes[i];
                    }

                    int firstPiece = (int) (fileOffset / pieceLength);

                    // 必须等目标文件的第一个 piece 下载且落盘可读才触发 ready：
                    // 1) 任意 piece 完成就起播 → 文件头还没数据（IJK -10000）
                    // 2) piece_finished 是在写盘前发的（异步磁盘 I/O），所以先 readPiece()，
                    //    等 ReadPieceAlert 回来（说明该 piece 已在存储里可读）再通知 ready
                    if (pieceIndex == firstPiece) {
                        Log.d(TAG, "alert: ★★★ FIRST piece of target file downloaded! piece=" + pieceIndex + " ★★★");
                        mPendingReadyPiece = firstPiece;
                        pieceAlert.handle().readPiece(firstPiece);
                        Log.d(TAG, "alert: readPiece() requested, waiting ReadPieceAlert before ready");
                    }
                } catch (Throwable t) {
                    Log.e(TAG, "alert: PieceFinishedAlert handling failed", t);
                }
            }
            // TODO: buffer progress callback
            return;
        }

        if (alert instanceof TorrentFinishedAlert) {
            // 下载完成：暂停做种（避免继续上传耗电/占带宽）。
            // 本地文件已完整，HTTP 代理仍在服务当前播放，不受影响。
            try {
                TorrentFinishedAlert finishedAlert = (TorrentFinishedAlert) alert;
                finishedAlert.handle().pause();
                Log.d(TAG, "alert: TorrentFinishedAlert - download complete, seeding paused");
            } catch (Throwable t) {
                Log.w(TAG, "alert: pause after finish failed", t);
            }
            return;
        }
    }

    /** 代理就绪：通知上层用本地 HTTP 代理地址起播 */
    private void notifyTorrentReady() {
        String filePath = mPendingFileName;
        long targetFileSize = mPendingFileSize;
        if (filePath == null || mHttpProxy == null) {
            return;
        }
        String proxyUrl = mHttpProxy.getUrl(filePath);
        mReadyNotified = true;
        String displayName = filePath.contains("/") ? filePath.substring(filePath.lastIndexOf("/") + 1) : filePath;
        Log.d(TAG, "alert: notifying ready, proxyUrl=" + proxyUrl + ", displayName=" + displayName);
        notifyReady(proxyUrl, displayName, targetFileSize);
    }

    private void notifyReady(String proxyUrl, String fileName, long fileSize) {
        mMainHandler.post(() -> {
            if (mCallback != null) mCallback.onReady(proxyUrl, fileName, fileSize);
        });
    }

    private void notifyError(String error) {
        mMainHandler.post(() -> {
            if (mCallback != null) mCallback.onError(error);
        });
    }

    private synchronized void acquireWakeLock() {
        if (mWakeLock == null) {
            PowerManager pm = (PowerManager) mContext.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                mWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OrangePlayer:TorrentFetch");
                mWakeLock.setReferenceCounted(false);
            }
        }
        if (mWakeLock != null && !mWakeLock.isHeld()) {
            mWakeLock.acquire(150000); // 150 秒超时，比 fetchMagnet 的 120 秒多一点
            Log.d(TAG, "acquireWakeLock: WakeLock acquired");
        }
    }

    /**
     * 启动前台服务防止进程被杀死
     */
    private synchronized void startForegroundService() {
        if (!mServiceStarted) {
            TorrentDownloadService.start(mContext);
            mServiceStarted = true;
            Log.d(TAG, "startForegroundService: started");
        }
    }

    /**
     * 停止前台服务
     */
    private synchronized void stopForegroundService() {
        if (mServiceStarted) {
            TorrentDownloadService.stop(mContext);
            mServiceStarted = false;
            Log.d(TAG, "stopForegroundService: stopped");
        }
    }

    private synchronized void releaseWakeLock() {
        if (mWakeLock != null && mWakeLock.isHeld()) {
            mWakeLock.release();
            Log.d(TAG, "releaseWakeLock: WakeLock released");
        }
    }

    /**
     * 在 alert 线程里处理每秒的状态快照：匹配目标 torrent，同步 piece 位图并回调下载进度。
     *
     * <p>不需要自建的轮询线程：SessionManager 的 alertsLoop 每 ≥1 秒会自动
     * postSessionStats()/postTorrentUpdates()，快照会自己到来。
     */
    private void handleStateUpdate(org.libtorrent4j.alerts.StateUpdateAlert alert) {
        org.libtorrent4j.Sha1Hash target = mTargetInfoHash;
        if (target == null) {
            return;
        }
        try {
            String targetHex = target.toHex();
            for (org.libtorrent4j.TorrentStatus status : alert.status()) {
                org.libtorrent4j.InfoHash hashes = status.getInfoHashes();
                String best = hashes != null && hashes.getBest() != null ? hashes.getBest().toHex() : null;
                if (best == null || !best.equalsIgnoreCase(targetHex)) {
                    continue;
                }
                syncPieceAvailability(status);
                processUrgentPieces();
                if (!mLoggedFlags) {
                    mLoggedFlags = true;
                    Log.d(TAG, "status flags=0x" + Integer.toHexString(status.flags().to_int())
                            + " seq=0x" + Integer.toHexString(
                            org.libtorrent4j.TorrentFlags.SEQUENTIAL_DOWNLOAD.to_int()));
                }
                long totalWanted = status.totalWanted();
                long totalWantedDone = status.totalWantedDone();
                int progress = totalWanted > 0 ? (int) (totalWantedDone * 100 / totalWanted) : 0;
                long downloadRate = status.downloadRate();
                long uploadRate = status.uploadRate();
                Log.d(TAG, "ProgressMonitor: overall progress=" + progress + "%, downloaded=" +
                        formatBytes(totalWantedDone) + "/" + formatBytes(totalWanted) +
                        ", speed=" + formatBytes(downloadRate) + "/s");
                mMainHandler.post(() -> {
                    if (mCallback != null) {
                        mCallback.onDownloadProgress(progress, downloadRate, uploadRate);
                    }
                });
                break;
            }
        } catch (Throwable t) {
            Log.w(TAG, "ProgressMonitor: failed to read status", t);
        }
    }

    /** 把 TorrentStatus.pieces() 位图拷成纯 Java 数组（alert 线程内），代理线程只读该数组 */
    private void syncPieceAvailability(org.libtorrent4j.TorrentStatus status) {
        try {
            org.libtorrent4j.PieceIndexBitfield pieces = status.pieces();
            if (pieces == null) {
                return;
            }
            int n = pieces.size();
            boolean[] bits = new boolean[n];
            for (int i = 0; i < n; i++) {
                bits[i] = pieces.getBit(i);
            }
            mPieceAvailability = bits;
        } catch (Throwable t) {
            Log.w(TAG, "syncPieceAvailability failed", t);
        }
    }

    /**
     * 格式化字节数为可读字符串
     */
    private String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + "B";
        } else if (bytes < 1024 * 1024) {
            return String.format("%.2fKB", bytes / 1024.0);
        } else if (bytes < 1024 * 1024 * 1024) {
            return String.format("%.2fMB", bytes / (1024.0 * 1024));
        } else {
            return String.format("%.2fGB", bytes / (1024.0 * 1024 * 1024));
        }
    }
}
