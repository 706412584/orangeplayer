package com.orange.downloader.task;

import com.orange.downloader.common.DownloadConstants;
import com.orange.downloader.model.VideoTaskItem;
import com.orange.downloader.utils.HttpUtils;
import com.orange.downloader.utils.LogUtils;
import com.orange.downloader.utils.VideoDownloadUtils;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public class BaseVideoDownloadTask extends VideoDownloadTask {

    private long mTotalLength;

    public BaseVideoDownloadTask(VideoTaskItem taskItem, Map<String, String> headers) {
        super(taskItem, headers);
        if (mHeaders == null) {
            mHeaders = new HashMap<>();
        }
        mCurrentCachedSize = taskItem.getDownloadSize();
        mTotalLength = taskItem.getTotalSize();
    }

    @Override
    public void startDownload() {
        mDownloadTaskListener.onTaskStart(mTaskItem.getUrl());
        startDownload(mCurrentCachedSize);
    }

    private void startDownload(long curLength) {
        if (mTaskItem.isCompleted()) {
            LogUtils.i(DownloadConstants.TAG, "BaseVideoDownloadTask local file.");
            notifyDownloadFinish();
            return;
        }
        mCurrentCachedSize = curLength;
        mDownloadExecutor = new ThreadPoolExecutor(
                THREAD_COUNT, THREAD_COUNT, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(), Executors.defaultThreadFactory(),
                new ThreadPoolExecutor.DiscardOldestPolicy());
        ThreadPoolExecutor executor = mDownloadExecutor;
        executor.execute(() -> {
            File videoFile;
            try {
                videoFile = new File(mSaveDir, mSaveName + VideoDownloadUtils.VIDEO_SUFFIX);
                if (!videoFile.exists()) {
                    videoFile.createNewFile();
                    mCurrentCachedSize = 0;
                } else {
                    mCurrentCachedSize = videoFile.length();
                }
            } catch (Exception e) {
                if (!executor.isShutdown()) notifyDownloadError(e);
                return;
            }

            InputStream inputStream = null;
            RandomAccessFile randomAccessFile = null;
            try {
                if (executor.isShutdown()) return;
                long offset = mCurrentCachedSize;
                if (offset == mTotalLength && offset > 0) {
                    notifyDownloadFinish();
                    return;
                }
                HttpURLConnection connection = openRange(offset);
                inputStream = connection.getInputStream();
                if (executor.isShutdown()) return;
                // If Range was ignored, writing the full response at the offset corrupts the file.
                if (offset > 0 && connection.getResponseCode() == HttpURLConnection.HTTP_OK) {
                    mCurrentCachedSize = 0;
                }
                mLastCachedSize = mCurrentCachedSize;
                mLastInvokeTime = android.os.SystemClock.elapsedRealtime();
                mSpeed = 0f;
                byte[] buf = new byte[BUFFER_SIZE];
                randomAccessFile = new RandomAccessFile(videoFile.getAbsolutePath(), "rw");
                randomAccessFile.seek(mCurrentCachedSize);
                int readLength;
                while ((readLength = inputStream.read(buf)) != -1) {
                    if (executor.isShutdown()) return;
                    if (mCurrentCachedSize + readLength > mTotalLength) {
                        randomAccessFile.write(buf, 0, (int) (mTotalLength - mCurrentCachedSize));
                        mCurrentCachedSize = mTotalLength;
                    } else {
                        randomAccessFile.write(buf, 0, readLength);
                        mCurrentCachedSize += readLength;
                    }
                    notifyDownloadProgress();
                    if (mDownloadFinished) break;
                }
                if (!mDownloadFinished && !executor.isShutdown()) throw new IOException("Incomplete video response");
            } catch (Exception e) {
                if (executor.isShutdown()) return; // Pause may interrupt a blocked read after resume.
                LogUtils.w(DownloadConstants.TAG, "FAILED, exception=" + e.getMessage());
                e.printStackTrace();
                notifyDownloadError(e);
            } finally {
                VideoDownloadUtils.close(inputStream);
                VideoDownloadUtils.close(randomAccessFile);
            }
        });
    }

    @Override
    public void pauseDownload() {
        if (mDownloadExecutor != null && !mDownloadExecutor.isShutdown()) {
            mDownloadExecutor.shutdownNow();
            notifyOnTaskPaused();
        }
    }

    @Override
    public void resumeDownload() {
        startDownload(mCurrentCachedSize);
    }

    private void notifyDownloadProgress() {
        if (mCurrentCachedSize >= mTotalLength) {
            mDownloadTaskListener.onTaskProgress(100, mTotalLength, mTotalLength, mSpeed);
            mPercent = 100.0f;
            notifyDownloadFinish();
        } else {
            float percent = mCurrentCachedSize * 1.0f * 100 / mTotalLength;
            if (!VideoDownloadUtils.isFloatEqual(percent, mPercent)) {
                // One network packet can produce several reads in the same millisecond.
                long nowTime = android.os.SystemClock.elapsedRealtime();
                long elapsed = nowTime - mLastInvokeTime;
                if (elapsed >= 500) {
                    mSpeed = (mCurrentCachedSize - mLastCachedSize) * 1000f / elapsed;
                    mLastInvokeTime = nowTime;
                    mLastCachedSize = mCurrentCachedSize;
                }
                mDownloadTaskListener.onTaskProgress(percent, mCurrentCachedSize, mTotalLength, mSpeed);
                mPercent = percent;
            }
        }
    }

    private void notifyDownloadError(Exception e) {
        notifyOnTaskFailed(e);
    }

    private void notifyDownloadFinish() {
        synchronized (mDownloadLock) {
            if (!mDownloadFinished) {
                // 单线程下载也需要重命名扩展名
                renameVideoFileToCorrectExtension();
                mDownloadTaskListener.onTaskFinished(mTotalLength);
                mDownloadFinished = true;
            }
        }
    }

    /**
     * 将临时 .video 文件重命名为正确的扩展名
     */
    private void renameVideoFileToCorrectExtension() {
        try {
            String tempFileName = mSaveName + VideoDownloadUtils.VIDEO_SUFFIX;
            File tempFile = new File(mSaveDir, tempFileName);
            
            if (!tempFile.exists()) {
                LogUtils.w(DownloadConstants.TAG, "[MP4_RENAME] Temp file not found: " + tempFile.getAbsolutePath());
                return;
            }
            
            String extension = getCorrectExtension();
            
            // 优先使用 title 作为文件名，如果没有 title 则使用 mSaveName (md5)
            String targetName = mTaskItem.getTitle();
            if (targetName != null && !targetName.isEmpty()) {
                targetName = targetName.replaceAll("[\\\\/:*?\"<>|]", "_"); // 移除非法字符
            } else {
                targetName = mSaveName;
            }
            
            String correctFileName = targetName + extension;
            File correctFile = new File(mSaveDir, correctFileName);
            
            // 处理同名文件冲突
            int counter = 1;
            while (correctFile.exists() && !correctFile.getAbsolutePath().equals(tempFile.getAbsolutePath())) {
                correctFileName = targetName + "_" + counter + extension;
                correctFile = new File(mSaveDir, correctFileName);
                counter++;
            }
            
            boolean renamed = tempFile.renameTo(correctFile);
            LogUtils.i(DownloadConstants.TAG, "[MP4_RENAME] Rename result: " + renamed + ", from=" + tempFileName + ", to=" + correctFileName);
            if (renamed) {
                mTaskItem.setFileName(correctFileName);
                mTaskItem.setFilePath(correctFile.getAbsolutePath());
            } else {
                mTaskItem.setFileName(tempFileName);
                mTaskItem.setFilePath(tempFile.getAbsolutePath());
            }
        } catch (Exception e) {
            LogUtils.e(DownloadConstants.TAG, "[MP4_RENAME] Error renaming file: " + e.getMessage());
        }
    }

    private String getCorrectExtension() {
        String mimeType = mTaskItem.getMimeType();
        if (mimeType != null) {
            if (mimeType.contains("mp4") || mimeType.contains("MP4")) return ".mp4";
            else if (mimeType.contains("webm")) return ".webm";
            else if (mimeType.contains("quicktime") || mimeType.contains("mov")) return ".mov";
            else if (mimeType.contains("3gp")) return ".3gp";
            else if (mimeType.contains("mkv")) return ".mkv";
        }
        String url = mTaskItem.getUrl();
        if (url != null) {
            String lowerUrl = url.toLowerCase();
            if (lowerUrl.contains(".mp4")) return ".mp4";
            if (lowerUrl.contains(".webm")) return ".webm";
            if (lowerUrl.contains(".mov")) return ".mov";
            if (lowerUrl.contains(".3gp")) return ".3gp";
            if (lowerUrl.contains(".mkv")) return ".mkv";
        }
        return ".mp4";
    }

    private HttpURLConnection openRange(long start) throws IOException {
        Map<String, String> headers = new HashMap<>(mHeaders);
        headers.put("Range", "bytes=" + start + "-");
        return HttpUtils.getConnection(mFinalUrl, headers, VideoDownloadUtils.getDownloadConfig().shouldIgnoreCertErrors());
    }

}
