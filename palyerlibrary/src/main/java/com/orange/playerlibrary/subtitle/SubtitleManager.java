package com.orange.playerlibrary.subtitle;

import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.media3.common.text.CueGroup;
import androidx.media3.ui.CaptionStyleCompat;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 字幕管理器
 * 支持 SRT、VTT 格式字幕的加载和显示
 */
public class SubtitleManager {

    private static final String TAG = "SubtitleManager";

    private Context mContext;
    private SubtitleView mSubtitleView;
    private androidx.media3.ui.SubtitleView mMedia3SubtitleView;
    private ViewGroup mPlayerContainer;
    private boolean mHasMedia3Cues;
    private List<SubtitleEntry> mSubtitles = new ArrayList<>();
    private Handler mHandler;
    private ExecutorService mExecutor;
    
    // 字幕状态
    private boolean mEnabled = false; // 默认关闭
    private boolean mLoaded = false;
    private String mCurrentSubtitlePath;
    /** 上次已显示的文本（updateSubtitle 内容未变时跳过动画，防闪烁） */
    private String mLastShownText;
    
    // 字幕样式
    private float mTextSize = 18f; // 默认18sp
    private int mTextColor = Color.WHITE;
    private int mBackgroundColor = 0x80000000; // 半透明黑色
    private int mBottomMargin = 10; // dp - 字幕位置
    
    // 进度提供者
    private ProgressProvider mProgressProvider;
    private Runnable mUpdateRunnable;
    private boolean mIsUpdating = false;
    private static final int UPDATE_INTERVAL = 100; // 100ms 更新一次

    // 字幕延迟（毫秒）：正值延后显示，负值提前显示。
    // 作用于渲染时间轴（position - delay），不触碰播放器 seek，跨引擎切换天然生效
    private long mSubtitleDelayMs = 0;

    public interface ProgressProvider {
        long getCurrentPosition();
        boolean isPlaying();

        /**
         * 当前播放源 URL，用于字幕归属校验：换视频后旧字幕的归属 URL 与新源
         * 不符即隐藏/丢弃。返回 null 表示无法判定，此时跳过校验。
         */
        String getSourceUrl();
    }
    
    public interface OnSubtitleLoadListener {
        void onLoadSuccess(int count);
        void onLoadFailed(String error);
    }

    public SubtitleManager(Context context) {
        mContext = context.getApplicationContext();
        mHandler = new Handler(Looper.getMainLooper());
        mExecutor = Executors.newSingleThreadExecutor();
    }

    /**
     * 绑定到播放器容器
     */
    public void attachToPlayer(ViewGroup playerContainer) {
        mPlayerContainer = playerContainer;
        if (mSubtitleView == null) {
            mSubtitleView = new SubtitleView(mContext);
            mSubtitleView.setTextSize(mTextSize);
            mSubtitleView.setTextColor(mTextColor);
            mSubtitleView.setBackgroundColor(mBackgroundColor);
        }
        
        // 移除旧的
        if (mSubtitleView.getParent() != null) {
            ((ViewGroup) mSubtitleView.getParent()).removeView(mSubtitleView);
        }
        
        // 添加到播放器容器底部
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        params.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL;
        params.bottomMargin = dpToPx(mBottomMargin);
        params.leftMargin = dpToPx(20);
        params.rightMargin = dpToPx(20);
        
        playerContainer.addView(mSubtitleView, params);
        attachMedia3SubtitleView(playerContainer);
        Log.d(TAG, "SubtitleView attached to player");
    }

    /**
     * 将 Media3 字幕视图挂到当前播放器容器。
     */
    public void attachMedia3SubtitleView(ViewGroup playerContainer) {
        if (playerContainer == null || mMedia3SubtitleView == null) {
            return;
        }
        if (mMedia3SubtitleView.getParent() != null) {
            ((ViewGroup) mMedia3SubtitleView.getParent()).removeView(mMedia3SubtitleView);
        }
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT);
        playerContainer.addView(mMedia3SubtitleView, params);
        // 置顶，避免被视频 TextureView / SurfaceView 覆盖导致字幕不可见
        mMedia3SubtitleView.bringToFront();
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            mMedia3SubtitleView.setZ(100f);
        }
    }
    
    /**
     * 重新附加到新的播放器容器（用于全屏切换）
     * 解决全屏模式下 SubtitleView 仍附加在旧播放器上的问题
     */
    public void reattachToPlayer(ViewGroup newPlayerContainer) {
        Log.d(TAG, "reattachToPlayer called, newPlayerContainer=" + newPlayerContainer);
        
        if (newPlayerContainer == null) {
            Log.e(TAG, "reattachToPlayer: newPlayerContainer is null!");
            return;
        }
        mPlayerContainer = newPlayerContainer;

        if (mSubtitleView == null) {
            Log.w(TAG, "reattachToPlayer: mSubtitleView is null, creating new one");
            mSubtitleView = new SubtitleView(mContext);
            mSubtitleView.setTextSize(mTextSize);
            mSubtitleView.setTextColor(mTextColor);
            mSubtitleView.setBackgroundColor(mBackgroundColor);
        }
        
        // 移除旧的父容器
        ViewGroup oldParent = (ViewGroup) mSubtitleView.getParent();
        if (oldParent != null) {
            Log.d(TAG, "reattachToPlayer: removing from old parent: " + oldParent.getClass().getSimpleName());
            oldParent.removeView(mSubtitleView);
        }
        
        // 添加到新的播放器容器底部
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        params.gravity = android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL;
        params.bottomMargin = dpToPx(mBottomMargin);
        params.leftMargin = dpToPx(20);
        params.rightMargin = dpToPx(20);
        
        newPlayerContainer.addView(mSubtitleView, params);
        attachMedia3SubtitleView(newPlayerContainer);
        Log.d(TAG, "reattachToPlayer: SubtitleView added to " + newPlayerContainer.getClass().getSimpleName());
        
        // 强制布局更新
        mSubtitleView.requestLayout();
        
        // 延迟检查附加状态
        mHandler.postDelayed(() -> {
            if (mSubtitleView != null) {
                Log.d(TAG, "reattachToPlayer (delayed check): isAttachedToWindow=" + (mSubtitleView.getWindowToken() != null)
                    + ", size=" + mSubtitleView.getWidth() + "x" + mSubtitleView.getHeight());
            }
        }, 500);
    }
    
    /**
     * 获取 Media3 原生字幕视图，用于渲染 ExoPlayer Cue（包括 ASS/SSA 样式）。
     */
    public androidx.media3.ui.SubtitleView getMedia3SubtitleView() {
        if (mMedia3SubtitleView == null) {
            mMedia3SubtitleView = new androidx.media3.ui.SubtitleView(mContext);
            mMedia3SubtitleView.setStyle(new CaptionStyleCompat(
                    mTextColor, Color.TRANSPARENT, Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK,
                    null));
            mMedia3SubtitleView.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,
                    mTextSize);
        }
        if (mPlayerContainer != null && mMedia3SubtitleView.getParent() == null) {
            attachMedia3SubtitleView(mPlayerContainer);
        }
        return mMedia3SubtitleView;
    }

    /**
     * 设置当前 Media3 Cue。
     */
    public void setMedia3Cues(CueGroup cueGroup) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mHandler.post(() -> setMedia3Cues(cueGroup));
            return;
        }
        androidx.media3.ui.SubtitleView view = getMedia3SubtitleView();
        if (cueGroup == null) {
            mHasMedia3Cues = false;
            view.setCues(null);
            view.setVisibility(View.GONE);
            return;
        }
        mHasMedia3Cues = !cueGroup.cues.isEmpty();
        view.setCues(cueGroup.cues);
        view.setVisibility(mEnabled && mHasMedia3Cues ? View.VISIBLE : View.GONE);
    }

    /**
     * 清除当前 Media3 Cue。
     */
    public void clearMedia3Cues() {
        mHasMedia3Cues = false;
        if (mMedia3SubtitleView != null) {
            mMedia3SubtitleView.setCues(null);
            mMedia3SubtitleView.setVisibility(View.GONE);
        }
    }

    /**
     * 设置进度提供者
     */
    public void setProgressProvider(ProgressProvider provider) {
        mProgressProvider = provider;
    }
    
    /**
     * 从 URL 加载字幕
     */
    public void loadSubtitle(String url, OnSubtitleLoadListener listener) {
        if (url == null || url.isEmpty()) {
            if (listener != null) {
                listener.onLoadFailed("URL is empty");
            }
            return;
        }
        
        final int generation = mGeneration;
        final String path = url;
        mExecutor.execute(() -> {
            try {
                String content;
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    content = downloadSubtitle(url);
                } else {
                    content = readLocalFile(url);
                }
                
                List<SubtitleEntry> subtitles = parseSubtitle(content, url);

                // 0 条目视为解析失败（如 ASS 声明支持但格式不符），不再静默成功
                if (subtitles.isEmpty()) {
                    final String failReason = AssParser.isAssContent(content)
                            ? "UNSUPPORTED_SUBTITLE_FORMAT: ASS 内容无法解析出字幕条目"
                            : "字幕解析结果为空（格式不匹配或文件损坏）";
                    Log.e(TAG, "Load subtitle failed: " + failReason);
                    mHandler.post(() -> {
                        if (generation == mGeneration && listener != null) {
                            listener.onLoadFailed(failReason);
                        }
                    });
                    return;
                }

                mHandler.post(() -> {
                    if (generation != mGeneration) return; // 已换集或释放，不能覆盖新视频的字幕
                    mCurrentSubtitlePath = path;
                    mSubtitles.clear();
                    mAppendedFrom = -1;   // 整体替换后原 ASR 追加区间失效
                    mSubtitles.addAll(subtitles);
                    // 归属当前播放源：换视频后该字幕不应继续显示
                    mSourceUrl = currentSourceUrl();
                    mLoaded = true;
                    Log.d(TAG, "Loaded " + subtitles.size() + " subtitle entries");
                    if (listener != null) {
                        listener.onLoadSuccess(subtitles.size());
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Load subtitle failed", e);
                mHandler.post(() -> {
                    if (generation == mGeneration && listener != null) {
                        listener.onLoadFailed(e.getMessage());
                    }
                });
            }
        });
    }
    
    /**
     * 从本地文件加载字幕
     */
    public void loadSubtitle(File file, OnSubtitleLoadListener listener) {
        if (file == null || !file.exists()) {
            if (listener != null) {
                listener.onLoadFailed("File not found");
            }
            return;
        }
        loadSubtitle(file.getAbsolutePath(), listener);
    }
    
    /**
     * 从 Uri 加载字幕（支持 SAF 文件选择器返回的 Uri）
     */
    public void loadSubtitle(Uri uri, OnSubtitleLoadListener listener) {
        if (uri == null) {
            if (listener != null) {
                listener.onLoadFailed("Uri is null");
            }
            return;
        }
        
        final int generation = mGeneration;
        final String path = uri.toString();
        mExecutor.execute(() -> {
            try {
                String content = readFromUri(uri);
                // 从 Uri 获取文件名来判断格式
                String fileName = getFileNameFromUri(uri);
                List<SubtitleEntry> subtitles = parseSubtitle(content, fileName != null ? fileName : ".srt");

                // 0 条目视为解析失败，不再静默成功
                if (subtitles.isEmpty()) {
                    final String failReason = AssParser.isAssContent(content)
                            ? "UNSUPPORTED_SUBTITLE_FORMAT: ASS 内容无法解析出字幕条目"
                            : "字幕解析结果为空（格式不匹配或文件损坏）";
                    Log.e(TAG, "Load subtitle from Uri failed: " + failReason);
                    mHandler.post(() -> {
                        if (generation == mGeneration && listener != null) {
                            listener.onLoadFailed(failReason);
                        }
                    });
                    return;
                }

                mHandler.post(() -> {
                    if (generation != mGeneration) return; // 已换集或释放，不能覆盖新视频的字幕
                    mCurrentSubtitlePath = path;
                    mSubtitles.clear();
                    mAppendedFrom = -1;   // 整体替换后原 ASR 追加区间失效
                    mSubtitles.addAll(subtitles);
                    // 归属当前播放源：换视频后该字幕不应继续显示
                    mSourceUrl = currentSourceUrl();
                    mLoaded = true;
                    Log.d(TAG, "Loaded " + subtitles.size() + " subtitle entries from Uri");
                    if (listener != null) {
                        listener.onLoadSuccess(subtitles.size());
                    }
                });
            } catch (Exception e) {
                Log.e(TAG, "Load subtitle from Uri failed", e);
                mHandler.post(() -> {
                    if (generation == mGeneration && listener != null) {
                        listener.onLoadFailed(e.getMessage());
                    }
                });
            }
        });
    }
    
    /**
     * 从 Uri 读取内容
     */
    private String readFromUri(Uri uri) throws Exception {
        try (InputStream is = mContext.getContentResolver().openInputStream(uri);
             BufferedReader reader = new BufferedReader(new InputStreamReader(is, "UTF-8"))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append("\n");
            }
            return sb.toString();
        }
    }
    
    /**
     * 从 Uri 获取文件名
     */
    private String getFileNameFromUri(Uri uri) {
        String fileName = null;
        if ("content".equals(uri.getScheme())) {
            try (android.database.Cursor cursor = mContext.getContentResolver().query(
                    uri, null, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                    if (nameIndex >= 0) {
                        fileName = cursor.getString(nameIndex);
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to get file name from Uri", e);
            }
        }
        if (fileName == null) {
            fileName = uri.getLastPathSegment();
        }
        return fileName;
    }
    
    /**
     * 字幕内容大小上限。
     *
     * <p>正常字幕远小于此：两小时影片的 SRT 约 100-200KB，ASS 带特效也就 1MB 上下。
     * 4MB 足够宽松，同时挡住「用户把视频地址填进字幕框」这类误操作——
     * 旧实现无上限，实测误填视频链接时 StringBuilder 要分配 546MB → OutOfMemoryError
     * （不是崩溃在解析，而是崩在读入阶段）。
     */
    private static final long MAX_SUBTITLE_BYTES = 4L * 1024 * 1024;

    /**
     * 按字节读入并限制总量；超限抛异常而不是 OOM。
     *
     * <p>按**字节**而非字符计数：中文在 UTF-8 下 1 字符 = 3 字节，
     * 用 {@code String.length()} 会把实际上限放大到约 3 倍。
     *
     * <p><b>行尾必须规范化成 {@code \n}</b>：解析器按 {@code split("\n\n")} 分块、
     * {@code split("\n")} 分行，且每个块只取第一个时间行。CRLF 字幕的块分隔是
     * {@code \r\n\r\n}，切不开——整个文件挤成一块，最终只剩第一条字幕。
     * 旧实现用 {@code BufferedReader.readLine()} 逐行读并统一补 {@code \n}，
     * 天然完成了这个规范化；改为按字节读后必须显式补回，否则 CRLF 字幕静默残废。
     *
     * @param declaredLength Content-Length（或文件长度），未知传 -1
     */
    private static String readAllLimited(InputStream is, long declaredLength, String what)
            throws Exception {
        if (declaredLength > MAX_SUBTITLE_BYTES) {
            throw new java.io.IOException(what + " 过大（" + (declaredLength / 1048576)
                    + "MB，上限 " + (MAX_SUBTITLE_BYTES / 1048576) + "MB）："
                    + "请确认填的是字幕文件地址（.srt/.ass/.vtt），不是视频地址");
        }
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream(
                declaredLength > 0 ? (int) Math.min(declaredLength, 1 << 16) : 8192);
        byte[] buf = new byte[8192];
        int n;
        long total = 0;
        while ((n = is.read(buf)) != -1) {
            total += n;
            if (total > MAX_SUBTITLE_BYTES) {
                // Content-Length 缺失或撒谎（分块传输）时，靠累计字节兜底
                throw new java.io.IOException(what + " 超过 "
                        + (MAX_SUBTITLE_BYTES / 1048576) + "MB 上限，已中止："
                        + "请确认填的是字幕文件地址（.srt/.ass/.vtt），不是视频地址");
            }
            bos.write(buf, 0, n);
        }
        // 行尾规范化（见方法注释）：CRLF/CR 一律转 LF，解析器的
        // split("\n\n") / split("\n") 才能正确切分
        return new String(bos.toByteArray(), "UTF-8")
                .replace("\r\n", "\n")
                .replace('\r', '\n');
    }

    /**
     * 下载字幕文件
     */
    private String downloadSubtitle(String urlStr) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(10000);

        try {
            // 用 getContentLength()（int，API 1 起可用）：minSdk 14 下不能调
            // getContentLengthLong()（API 24+），旧设备会 NoSuchMethodError。
            // 本上限只有 4MB，int 足够。
            int declared = conn.getContentLength();
            try (InputStream is = conn.getInputStream()) {
                return readAllLimited(is, declared, "字幕文件");
            }
        } finally {
            conn.disconnect();
        }
    }

    /**
     * 读取本地文件
     */
    private String readLocalFile(String path) throws Exception {
        File f = new File(path);
        try (FileInputStream fis = new FileInputStream(f)) {
            return readAllLimited(fis, f.length(), "字幕文件");
        }
    }
    
    /**
     * 解析字幕内容
     */
    private List<SubtitleEntry> parseSubtitle(String content, String path) {
        String lowerPath = path.toLowerCase();
        if (lowerPath.endsWith(".srt")) {
            return parseSrt(content);
        } else if (lowerPath.endsWith(".vtt")) {
            return parseVtt(content);
        } else if (lowerPath.endsWith(".ass") || lowerPath.endsWith(".ssa")) {
            return AssParser.parse(content);
        } else {
            // 尝试自动检测格式
            if (content.contains("WEBVTT")) {
                return parseVtt(content);
            }
            if (AssParser.isAssContent(content)) {
                return AssParser.parse(content);
            }
            return parseSrt(content);
        }
    }

    /**
     * 解析 SRT 格式字幕
     */
    private List<SubtitleEntry> parseSrt(String content) {
        List<SubtitleEntry> entries = new ArrayList<>();
        // SRT 时间格式: 00:00:00,000 --> 00:00:00,000
        Pattern timePattern = Pattern.compile(
                "(\\d{2}):(\\d{2}):(\\d{2})[,\\.](\\d{3})\\s*-->\\s*(\\d{2}):(\\d{2}):(\\d{2})[,\\.](\\d{3})");
        
        String[] blocks = content.split("\n\n");
        for (String block : blocks) {
            String[] lines = block.trim().split("\n");
            if (lines.length < 2) continue;
            
            // 查找时间行
            for (int i = 0; i < lines.length; i++) {
                Matcher matcher = timePattern.matcher(lines[i]);
                if (matcher.find()) {
                    long startTime = parseTime(matcher.group(1), matcher.group(2), 
                            matcher.group(3), matcher.group(4));
                    long endTime = parseTime(matcher.group(5), matcher.group(6), 
                            matcher.group(7), matcher.group(8));
                    
                    // 收集字幕文本（时间行之后的所有行）
                    StringBuilder text = new StringBuilder();
                    int speaker = SubtitleEntry.NO_SPEAKER;
                    for (int j = i + 1; j < lines.length; j++) {
                        String cleaned = cleanSubtitleText(lines[j]);
                        // 说话人标记只在正文首行，剥回 speaker 字段，
                        // 不让 [S1] 留在 text 里（翻译取的就是 getText()）
                        if (text.length() == 0) {
                            speaker = SubtitleEntry.parseSpeakerPrefix(cleaned);
                            text.append(SubtitleEntry.stripSpeakerPrefix(cleaned));
                        } else {
                            text.append("\n").append(cleaned);
                        }
                    }

                    if (text.length() > 0) {
                        SubtitleEntry entry = new SubtitleEntry(startTime, endTime, text.toString());
                        entry.setSpeaker(speaker);
                        entries.add(entry);
                    }
                    break;
                }
            }
        }
        return entries;
    }
    
    /**
     * 解析 VTT 格式字幕
     */
    private List<SubtitleEntry> parseVtt(String content) {
        List<SubtitleEntry> entries = new ArrayList<>();
        // VTT 时间格式: 00:00:00.000 --> 00:00:00.000 或 00:00.000 --> 00:00.000
        Pattern timePattern = Pattern.compile(
                "(?:(\\d{2}):)?(\\d{2}):(\\d{2})[,\\.](\\d{3})\\s*-->\\s*(?:(\\d{2}):)?(\\d{2}):(\\d{2})[,\\.](\\d{3})");
        
        String[] blocks = content.split("\n\n");
        for (String block : blocks) {
            if (block.trim().startsWith("WEBVTT") || block.trim().startsWith("NOTE")) {
                continue;
            }
            
            String[] lines = block.trim().split("\n");
            if (lines.length < 2) continue;
            
            for (int i = 0; i < lines.length; i++) {
                Matcher matcher = timePattern.matcher(lines[i]);
                if (matcher.find()) {
                    String h1 = matcher.group(1) != null ? matcher.group(1) : "00";
                    String h2 = matcher.group(5) != null ? matcher.group(5) : "00";
                    
                    long startTime = parseTime(h1, matcher.group(2), matcher.group(3), matcher.group(4));
                    long endTime = parseTime(h2, matcher.group(6), matcher.group(7), matcher.group(8));
                    
                    StringBuilder text = new StringBuilder();
                    for (int j = i + 1; j < lines.length; j++) {
                        if (text.length() > 0) text.append("\n");
                        text.append(cleanSubtitleText(lines[j]));
                    }
                    
                    if (text.length() > 0) {
                        entries.add(new SubtitleEntry(startTime, endTime, text.toString()));
                    }
                    break;
                }
            }
        }
        return entries;
    }
    
    /**
     * 解析时间为毫秒
     */
    private long parseTime(String hours, String minutes, String seconds, String millis) {
        return Long.parseLong(hours) * 3600000
                + Long.parseLong(minutes) * 60000
                + Long.parseLong(seconds) * 1000
                + Long.parseLong(millis);
    }
    
    /**
     * 清理字幕文本（移除 HTML 标签等）
     */
    private String cleanSubtitleText(String text) {
        // 移除 HTML 标签
        text = text.replaceAll("<[^>]+>", "");
        // 移除 VTT 样式标记
        text = text.replaceAll("\\{[^}]+\\}", "");
        return text.trim();
    }
    
    /**
     * 开始字幕更新
     */
    public void start() {
        if (mIsUpdating) return;
        mIsUpdating = true;
        
        mUpdateRunnable = new Runnable() {
            @Override
            public void run() {
                updateSubtitle();
                if (mIsUpdating) {
                    mHandler.postDelayed(this, UPDATE_INTERVAL);
                }
            }
        };
        mHandler.post(mUpdateRunnable);
        Log.d(TAG, "Subtitle update started");
    }
    
    /**
     * 停止字幕更新
     */
    public void stop() {
        mIsUpdating = false;
        if (mUpdateRunnable != null) {
            mHandler.removeCallbacks(mUpdateRunnable);
        }
        Log.d(TAG, "Subtitle update stopped");
    }
    
    /**
     * 更新字幕显示
     */
    private void updateSubtitle() {
        // [诊断] 打印各显示条件，定位字幕不显示根因
        if (!mEnabled || !mLoaded || mSubtitleView == null || mProgressProvider == null) {
            Log.d(TAG, "updateSubtitle: skip mEnabled=" + mEnabled + " mLoaded=" + mLoaded
                    + " view=" + (mSubtitleView != null)
                    + " attached=" + (mSubtitleView != null && mSubtitleView.getParent() != null)
                    + " provider=" + (mProgressProvider != null));
            return;
        }

        long position = mProgressProvider.getCurrentPosition();
        // 应用字幕延迟：正值延后显示（查询更早的时间轴），负值提前
        long adjustedPosition = position - mSubtitleDelayMs;
        // 归属校验：换视频后旧字幕的归属 URL 与当前源不符 → 直接隐藏
        SubtitleEntry current = isSourceMatched()
                ? findSubtitleAt(adjustedPosition) : null;

        if (current != null) {
            // 显示用清洗：去尾部标点（字幕惯例）。整条只有标点时清洗为空，
            // 按未命中处理（隐藏），避免出现空白字幕条。
            String text = SubtitleEntry.stripTrailingPunctuation(current.getText());
            // 说话人标签只加在显示串上，不动 current.getText()（翻译输入必须纯净）
            String label = current.speakerLabel();
            if (text != null && !text.isEmpty() && label != null) {
                text = "[" + label + "] " + text;
            }
            if (text != null && !text.isEmpty()) {
                if (text.equals(mLastShownText) && mSubtitleView.isSubtitleShowing()) {
                    // 内容未变且正在显示：跳过动画，防 100ms 轮询反复淡入导致闪烁
                    return;
                }
                mLastShownText = text;
                // 必须走 setSubtitleText（内部 showWithAnimation 把 alpha 置 1 并显示）：
                // 直接 setText + setVisibility 时 SubtitleView 的 alpha 仍为 0（初始隐藏态），
                // 文字"已设置但完全透明"——普通字幕循环此前永不显示、仅 OCR 的 showText
                // 显式 setAlpha(1f) 才可见的根因。
                mSubtitleView.setSubtitleText(text);
                return;
            }
        }
        // 未命中（或清洗后为空）：立即隐藏（文字+背景条一起消失）。
        // 不用 clearSubtitle()——其 scheduleHide 有 2s 默认延迟（mHideDelay），
        // 且淡出动画期间 mIsShowing 仍 true，100ms 轮询会反复重启动画导致
        // 半透明背景条永久挂屏。hideImmediately() 同步复位视图状态。
        if (mLastShownText != null || mSubtitleView.isSubtitleShowing()) {
            mLastShownText = null;
            mSubtitleView.hideImmediately();
        }
    }

    /**
     * 设置字幕延迟（毫秒）。正值延后显示，负值提前显示，0 恢复同步。
     * 仅影响渲染时间轴，不触碰播放器。
     */
    public void setSubtitleDelayMs(long delayMs) {
        mSubtitleDelayMs = delayMs;
        Log.d(TAG, "Subtitle delay set to " + delayMs + "ms");
    }

    /**
     * 获取当前字幕延迟（毫秒）
     */
    public long getSubtitleDelayMs() {
        return mSubtitleDelayMs;
    }
    
    /**
     * 查找当前时间点的字幕
     */
    private SubtitleEntry findSubtitleAt(long position) {
        for (SubtitleEntry entry : mSubtitles) {
            if (position >= entry.getStartTime() && position <= entry.getEndTime()) {
                return entry;
            }
        }
        return null;
    }
    
    // ===== 字幕控制方法 =====
    
    public void show() {
        mEnabled = true;
        if (mSubtitleView != null) {
            mSubtitleView.setVisibility(View.VISIBLE);
        }
        if (mMedia3SubtitleView != null && mHasMedia3Cues) {
            mMedia3SubtitleView.setVisibility(View.VISIBLE);
        }
    }

    public void hide() {
        mEnabled = false;
        if (mSubtitleView != null) {
            mSubtitleView.setVisibility(View.GONE);
        }
        if (mMedia3SubtitleView != null) {
            mMedia3SubtitleView.setVisibility(View.GONE);
        }
    }
    
    /**
     * 直接显示文字（用于 OCR 翻译字幕）
     * @param text 要显示的文字
     */
    public void showText(String text) {
        // 确保在主线程执行
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mHandler.post(() -> showTextInternal(text));
        } else {
            showTextInternal(text);
        }
    }
    
    /**
     * 内部方法：显示文字（必须在主线程调用）
     */
    private void showTextInternal(String text) {
        if (mSubtitleView == null) {
            Log.w(TAG, "showText: mSubtitleView is null!");
            return;
        }
        
        // 调试日志：检查 SubtitleView 状态
        boolean isAttached = mSubtitleView.getWindowToken() != null;
        int width = mSubtitleView.getWidth();
        int height = mSubtitleView.getHeight();
        android.view.ViewParent parent = mSubtitleView.getParent();
        
        Log.d(TAG, "showText: text=" + (text != null && text.length() > 0 ? text.substring(0, Math.min(20, text.length())) + "..." : "empty"));
        Log.d(TAG, "showText: mSubtitleView=" + mSubtitleView + " (hashCode=" + System.identityHashCode(mSubtitleView) + ")");
        Log.d(TAG, "showText: isAttachedToWindow=" + isAttached + ", size=" + width + "x" + height);
        Log.d(TAG, "showText: parent=" + (parent != null ? parent.getClass().getSimpleName() : "null") + 
                   " (hashCode=" + (parent != null ? System.identityHashCode(parent) : 0) + ")");
        
        if (!isAttached) {
            Log.e(TAG, "showText: SubtitleView is NOT attached to window! Subtitle will not be visible.");
            Log.e(TAG, "showText: This is likely a stale SubtitleView instance from before fullscreen switch.");
            Log.e(TAG, "showText: Need to call reattachToPlayer() after fullscreen switch!");
            return; // 不显示，因为视图未附加
        }
        
        // 禁用动画，直接显示（语音识别需要立即显示，不能等待淡入动画）
        mSubtitleView.setAnimationEnabled(false);
        
        // 禁用自动隐藏（语音识别字幕由外部控制显示时间）
        mSubtitleView.setAutoHideEnabled(false);
        
        // 直接设置文本和可见性，不使用 setSubtitleText（避免动画问题）
        if (text == null || text.isEmpty()) {
            mSubtitleView.setText("");
            mSubtitleView.setVisibility(View.GONE);
        } else {
            mSubtitleView.setText(text);
            mSubtitleView.setVisibility(View.VISIBLE);
            mSubtitleView.setAlpha(1f);
            
            // 强制立即测量和布局，确保尺寸正确
            // 关键：从 GONE 变为 VISIBLE 时，必须先 measure 再 layout
            if (width == 0 || height == 0) {
                // 获取父容器尺寸
                if (parent instanceof android.view.ViewGroup) {
                    android.view.ViewGroup parentView = (android.view.ViewGroup) parent;
                    int parentWidth = parentView.getWidth();
                    int parentHeight = parentView.getHeight();
                    
                    Log.d(TAG, "showText: parent size=" + parentWidth + "x" + parentHeight);
                    
                    // 强制测量（使用父容器尺寸作为约束）
                    int widthSpec = android.view.View.MeasureSpec.makeMeasureSpec(
                        parentWidth - dpToPx(40), // 减去左右边距
                        android.view.View.MeasureSpec.AT_MOST);
                    int heightSpec = android.view.View.MeasureSpec.makeMeasureSpec(
                        parentHeight,
                        android.view.View.MeasureSpec.AT_MOST);
                    mSubtitleView.measure(widthSpec, heightSpec);
                    
                    // 强制布局
                    android.view.ViewGroup.LayoutParams lp = mSubtitleView.getLayoutParams();
                    if (lp instanceof android.widget.FrameLayout.LayoutParams) {
                        android.widget.FrameLayout.LayoutParams flp = (android.widget.FrameLayout.LayoutParams) lp;
                        int left = flp.leftMargin;
                        int top = parentHeight - mSubtitleView.getMeasuredHeight() - flp.bottomMargin;
                        int right = left + mSubtitleView.getMeasuredWidth();
                        int bottom = top + mSubtitleView.getMeasuredHeight();
                        mSubtitleView.layout(left, top, right, bottom);
                        
                        Log.d(TAG, "showText: forced layout, new size=" + mSubtitleView.getWidth() + "x" + mSubtitleView.getHeight());
                    }
                }
            }
            
            // 确保重绘
            mSubtitleView.invalidate();
        }
        
        Log.d(TAG, "showText: visibility=" + mSubtitleView.getVisibility() + ", alpha=" + mSubtitleView.getAlpha());
    }
    
    public void toggle() {
        if (mEnabled) {
            hide();
        } else {
            show();
        }
    }
    
    public boolean isEnabled() {
        return mEnabled;
    }
    
    public boolean isLoaded() {
        return mLoaded;
    }
    
    public void setTextSize(float size) {
        mTextSize = size;
        if (mSubtitleView != null) {
            mSubtitleView.setTextSize(size);
        }
        if (mMedia3SubtitleView != null) {
            mMedia3SubtitleView.setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, size);
        }
    }
    
    public void setTextColor(int color) {
        mTextColor = color;
        if (mSubtitleView != null) {
            mSubtitleView.setTextColor(color);
        }
        if (mMedia3SubtitleView != null) {
            mMedia3SubtitleView.setStyle(new CaptionStyleCompat(
                    color, Color.TRANSPARENT, Color.TRANSPARENT,
                    CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK,
                    null));
        }
    }
    
    public void setBottomMargin(int marginDp) {
        mBottomMargin = marginDp;
        if (mSubtitleView != null && mSubtitleView.getParent() != null) {
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) mSubtitleView.getLayoutParams();
            params.bottomMargin = dpToPx(marginDp);
            mSubtitleView.setLayoutParams(params);
        }
    }
    
    public void clear() {
        mGeneration++;   // 作废在途的异步 append
        mSubtitles.clear();
        mAppendedFrom = -1;
        mSourceUrl = null;
        mLoaded = false;
        mCurrentSubtitlePath = null;
        mLastShownText = null;
        if (mSubtitleView != null) {
            mSubtitleView.setText("");
            mSubtitleView.hideImmediately();
        }
        clearMedia3Cues();
    }

    /**
     * 增量追加字幕条目（渐进 ASR：边识别边注入）。
     * 与 loadSubtitle 的整体替换不同，本方法保留已有条目。
     * 渲染为 100ms 全量线性扫描，追加顺序不影响命中。
     */
    public void appendSubtitles(final List<SubtitleEntry> entries) {
        appendSubtitles(entries, null);
    }

    /**
     * 增量追加字幕条目（渐进 ASR：边识别边注入）。
     * 与 loadSubtitle 的整体替换不同，本方法保留同源已有条目。
     *
     * @param sourceUrl 这批字幕归属的播放源。传 null 时取当前源。
     *                  必须由调用方传入「识别时所在的源」——换视频后在途的
     *                  旧会话结果会带着旧 URL 到达，据此丢弃而不是污染新视频。
     */
    public void appendSubtitles(final List<SubtitleEntry> entries, final String sourceUrl) {
        appendSubtitles(entries, sourceUrl, null);
    }

    /**
     * 追加回调：把**实际写入位置**告知调用方。
     *
     * 存在的原因：字幕列表可能被整表替换（加载外挂字幕）或清空，调用方无法用
     * 计数器推断下标——推断出的下标一旦与列表实际状态不符，按该下标回写的译文
     * 就会覆盖到别的条目上（真机可达：会话中途加载外挂字幕 / 同一视频再次生成）。
     */
    public interface AppendCallback {
        /** 成功追加，startIdx 为本批首条在列表中的下标 */
        void onAppended(int startIdx);

        /** 本批被丢弃（不属于当前播放源 / 会话已切换），不应据此翻译或计数 */
        void onDiscarded();
    }

    /**
     * 增量追加字幕条目（渐进 ASR：边识别边注入）。
     * 与 loadSubtitle 的整体替换不同，本方法保留同源已有条目。
     *
     * @param sourceUrl 这批字幕归属的播放源。传 null 时取当前源。
     *                  必须由调用方传入「识别时所在的源」——换视频后在途的
     *                  旧会话结果会带着旧 URL 到达，据此丢弃而不是污染新视频。
     * @param callback  追加结果回调（主线程）；传 null 表示不关心
     */
    public void appendSubtitles(final List<SubtitleEntry> entries, final String sourceUrl,
                                final AppendCallback callback) {
        if (entries == null || entries.isEmpty()) {
            if (callback != null) {
                callback.onDiscarded();
            }
            return;
        }
        final int generation = mGeneration;
        mHandler.post(() -> {
            if (generation != mGeneration) {
                if (callback != null) {
                    callback.onDiscarded();
                }
                return;
            }
            String owning = sourceUrl != null ? sourceUrl : currentSourceUrl();
            String playing = currentSourceUrl();
            // 归属校验①：这批字幕不属于当前播放源（换视频后在途的旧结果）→ 丢弃
            if (owning != null && playing != null && !owning.equals(playing)) {
                Log.d(TAG, "appendSubtitles: 丢弃非当前源的 " + entries.size() + " 条字幕");
                if (callback != null) {
                    callback.onDiscarded();
                }
                return;
            }
            // 归属校验②：列表里存的是别的源的字幕（换视频后尚未清理）→ 先清空
            if (owning != null && mSourceUrl != null && !owning.equals(mSourceUrl)) {
                Log.d(TAG, "appendSubtitles: 源已切换，清空旧字幕 " + mSubtitles.size() + " 条");
                mSubtitles.clear();
                mAppendedFrom = -1;   // 清空后由下方按新起点重新记录
                mLastShownText = null;
                if (mSubtitleView != null) {
                    mSubtitleView.hideImmediately();
                }
            }
            if (owning != null) {
                mSourceUrl = owning;
            }
            final int startIdx = mSubtitles.size();   // 实际写入位置
            mSubtitles.addAll(entries);
            mLoaded = true;
            if (mAppendedFrom < 0) {
                mAppendedFrom = startIdx;   // 本视频首批 ASR 字幕的位置
            }
            Log.d(TAG, "Appended " + entries.size() + " subtitle entries, total="
                    + mSubtitles.size() + " (from idx " + startIdx + ")");
            if (callback != null) {
                callback.onAppended(startIdx);
            }
        });
    }

    /** 字幕归属的播放源 URL；条目与当前源不符时不显示 */
    private volatile String mSourceUrl;

    /**
     * 渐进 ASR 追加字幕的起始下标（首次 append 的位置）；-1 表示当前没有 ASR 字幕。
     * 关闭「边看边识别」时据此回收识别产物，同时保留用户已加载的外挂字幕。
     */
    private int mAppendedFrom = -1;

    /**
     * 回收渐进 ASR 追加的字幕（关闭「边看边识别」时调用）。
     * 只清 {@link #appendSubtitles} 注入的部分——用户此前加载的外挂字幕（位于
     * 追加起点之前）保留，避免关识别连带动用户自己的字幕。
     */
    public void clearAppended() {
        mHandler.post(() -> {
            if (mAppendedFrom < 0) {
                return;
            }
            int removed = 0;
            if (mAppendedFrom < mSubtitles.size()) {
                removed = mSubtitles.size() - mAppendedFrom;
                mSubtitles.subList(mAppendedFrom, mSubtitles.size()).clear();
            }
            mAppendedFrom = -1;
            mLastShownText = null;
            if (mSubtitleView != null) {
                mSubtitleView.hideImmediately();
                if (mSubtitles.isEmpty()) {
                    mSubtitleView.setText("");
                }
            }
            clearMedia3Cues();
            Log.d(TAG, "clearAppended: 回收 ASR 字幕 " + removed + " 条，剩余 "
                    + mSubtitles.size() + " 条");
        });
    }

    /** 当前播放源 URL（无法判定时返回 null） */
    private String currentSourceUrl() {
        try {
            return mProgressProvider != null ? mProgressProvider.getSourceUrl() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 渲染前校验字幕归属：换视频后旧字幕立即隐藏，不等新源开始识别 */
    private boolean isSourceMatched() {
        String now = currentSourceUrl();
        if (now == null || mSourceUrl == null) {
            return true;   // 无法判定时不拦截（本地文件/异常路径）
        }
        return now.equals(mSourceUrl);
    }

    /** 字幕世代号：clear() 自增，用于丢弃旧播放源在途的加载和追加。 */
    private volatile int mGeneration;

    public void release() {
        stop();
        clear();
        if (mSubtitleView != null && mSubtitleView.getParent() != null) {
            ((ViewGroup) mSubtitleView.getParent()).removeView(mSubtitleView);
        }
        if (mMedia3SubtitleView != null && mMedia3SubtitleView.getParent() != null) {
            ((ViewGroup) mMedia3SubtitleView.getParent()).removeView(mMedia3SubtitleView);
        }
        mMedia3SubtitleView = null;
        mPlayerContainer = null;
        mSubtitleView = null;
        mExecutor.shutdown();
    }
    
    public String getCurrentSubtitlePath() {
        return mCurrentSubtitlePath;
    }

    public int getSubtitleCount() {
        return mSubtitles.size();
    }

    /**
     * 只读访问字幕条目（AI 批翻译等场景需要整体读取/回写）。
     * 返回视图副本，外部改动不影响内部列表结构，但可修改 SubtitleEntry 文本字段。
     */
    public java.util.List<SubtitleEntry> getSubtitles() {
        return new java.util.ArrayList<>(mSubtitles);
    }

    /**
     * AI 批翻译回写：把翻译结果写回字幕条目文本并刷新显示。
     * @param translatedTexts 按字幕列表顺序的译文数组；null 元素表示该条保持原文
     * @return 实际回写条数
     */
    public int applyAiTranslation(String[] translatedTexts) {
        return applyAiTranslationFrom(0, translatedTexts);
    }

    /**
     * 增量回写译文（渐进 ASR 边识别边翻译：每批译文只覆盖对应的新条目）。
     *
     * @param startIdx          起始条目下标（含）；对齐渐进会话提交的批次起点
     * @param translatedTexts   译文数组，translatedTexts[0] 对应 mSubtitles[startIdx]
     * @return 实际写入条数
     */
    public int applyAiTranslationFrom(int startIdx, String[] translatedTexts) {
        if (translatedTexts == null || startIdx < 0 || startIdx >= mSubtitles.size()) {
            return 0;
        }
        int written = 0;
        int limit = Math.min(translatedTexts.length, mSubtitles.size() - startIdx);
        for (int i = 0; i < limit; i++) {
            String t = translatedTexts[i];
            if (t != null && !t.trim().isEmpty()) {
                mSubtitles.get(startIdx + i).setText(t.trim());
                written++;
            }
        }
        // 刷新当前帧字幕显示
        if (mProgressProvider != null && mSubtitleView != null) {
            updateSubtitle();
        }
        return written;
    }

    private int dpToPx(int dp) {
        return (int) (dp * mContext.getResources().getDisplayMetrics().density);
    }
}
