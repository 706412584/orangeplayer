package com.orange.playerlibrary.torrent;

import android.net.Uri;
import android.util.Log;

import org.libtorrent4j.TorrentHandle;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public class LocalHttpProxy {

    private static final String TAG = "LocalHttpProxy";

    /** 查询某 piece 是否已下载（由 TorrentPlayerManager 维护纯 Java 位图，不碰 native） */
    public interface PieceAvailability {
        boolean isPieceAvailable(int pieceIndex);

        /** 播放器正阻塞等待这个 piece，请下载器优先下（默认忽略） */
        default void onPieceNeeded(int pieceIndex) {
        }
    }

    /**
     * 构造时在 alert 线程里取一次保存目录并缓存：请求处理线程不能再去碰
     * TorrentHandle 的 native 方法（与 alert 线程并发使用同一 handle 曾致 SIGSEGV）。
     */
    private final String mSavePath;
    private final AtomicBoolean mRunning = new AtomicBoolean(false);

    /** 当前播放的目标文件（与请求路径匹配后才按 piece 位图阻塞等待） */
    private final String mTargetPath;
    /** 目标文件在 torrent 字节流中的起始偏移 */
    private final long mFileOffset;
    private final int mPieceLength;
    private final PieceAvailability mAvailability;

    private ServerSocket mServerSocket;
    private Thread mThread;
    private int mPort;

    public LocalHttpProxy(TorrentHandle torrent, String targetPath, long fileOffset,
                          int pieceLength, PieceAvailability availability) {
        String path = null;
        try {
            // 1.2.x savePath() returns String
            path = torrent.savePath();
        } catch (Throwable ignored) {
        }
        mSavePath = path;
        mTargetPath = targetPath;
        mFileOffset = fileOffset;
        mPieceLength = pieceLength;
        mAvailability = availability;
    }

    public void start() {
        if (mRunning.get()) return;
        try {
            // 只监听回环地址：否则局域网内任何设备都能访问正在下载的视频。
            // 必须显式用 IPv4 127.0.0.1：Android 上 getLoopbackAddress() 可能回 ::1，
            // 而播放器连的 URL 是 127.0.0.1（IPv4），会 Connection refused。
            mServerSocket = new ServerSocket(0, 50,
                    InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
            mPort = mServerSocket.getLocalPort();
            mRunning.set(true);
            mThread = new Thread(this::loop, "TorrentHttpProxy");
            mThread.start();
        } catch (IOException e) {
            Log.e(TAG, "start failed", e);
        }
    }

    public void stop() {
        mRunning.set(false);
        if (mServerSocket != null) {
            try {
                mServerSocket.close();
            } catch (IOException ignored) {
            }
            mServerSocket = null;
        }
        if (mThread != null) {
            mThread.interrupt();
            mThread = null;
        }
    }

    public int getPort() {
        return mPort;
    }

    public String getUrl(String fileName) {
        // 路径段要编码：文件名含空格/中文/括号时直接拼进 URL 会破坏 HTTP 请求行
        return "http://127.0.0.1:" + mPort + "/" + Uri.encode(fileName, "/");
    }

    private void loop() {
        while (mRunning.get()) {
            try {
                Socket client = mServerSocket.accept();
                new Thread(() -> handle(client), "TorrentHttpProxyClient").start();
            } catch (IOException e) {
                if (mRunning.get()) {
                    Log.e(TAG, "accept failed", e);
                }
            }
        }
    }

    private void handle(Socket client) {
        try {
            InputStream input = client.getInputStream();
            OutputStream output = client.getOutputStream();

            String request = readRequest(input);
            if (request == null || request.isEmpty()) {
                client.close();
                return;
            }

            String[] lines = request.split("\r\n");
            String[] first = lines[0].split(" ");
            if (first.length < 2) {
                client.close();
                return;
            }

            String method = first[0];
            String encodedPath = first[1];
            if (encodedPath.startsWith("/")) encodedPath = encodedPath.substring(1);
            String path = Uri.decode(encodedPath);

            long rangeStart = 0;
            long rangeEnd = -1;
            boolean hasRange = false;

            for (String line : lines) {
                if (line.toLowerCase().startsWith("range:")) {
                    hasRange = true;
                    String rangeValue = line.substring(6).trim();
                    if (rangeValue.startsWith("bytes=")) {
                        String[] parts = rangeValue.substring(6).split("-");
                        if (parts.length >= 1 && !parts[0].isEmpty()) {
                            rangeStart = Long.parseLong(parts[0]);
                        }
                        if (parts.length >= 2 && !parts[1].isEmpty()) {
                            rangeEnd = Long.parseLong(parts[1]);
                        }
                    }
                }
            }

            File saveDir = getSaveDir();
            File file = new File(saveDir, path);
            if (!file.exists()) {
                writeNotFound(output);
                client.close();
                return;
            }

            long fileSize = file.length();
            if (rangeEnd < 0) rangeEnd = fileSize - 1;
            if (rangeEnd >= fileSize) rangeEnd = fileSize - 1;
            long contentLength = rangeEnd - rangeStart + 1;

            // 目标文件在边下边播时按 piece 位图阻塞等待未下载区间；
            // 其他文件（字幕等）不经过这道闸门
            boolean gated = mAvailability != null && mPieceLength > 0
                    && mTargetPath != null && mTargetPath.equals(path);

            String header;
            if (hasRange) {
                header = String.format(Locale.US,
                        "HTTP/1.1 206 Partial Content\r\n" +
                                "Content-Type: application/octet-stream\r\n" +
                                "Content-Length: %d\r\n" +
                                "Content-Range: bytes %d-%d/%d\r\n" +
                                "Accept-Ranges: bytes\r\n" +
                                "Connection: close\r\n\r\n",
                        contentLength, rangeStart, rangeEnd, fileSize);
            } else {
                header = String.format(Locale.US,
                        "HTTP/1.1 200 OK\r\n" +
                                "Content-Type: application/octet-stream\r\n" +
                                "Content-Length: %d\r\n" +
                                "Accept-Ranges: bytes\r\n" +
                                "Connection: close\r\n\r\n",
                        fileSize);
            }
            output.write(header.getBytes());

            if (!"HEAD".equalsIgnoreCase(method)) {
                if (gated) {
                    // 本次 Range 可能还没下载（如 mp4 的 moov 在文件尾）：把区间开头几个 piece 报给下载器插队
                    notifyNeededPieces(rangeStart, rangeEnd);
                }
                sendFile(output, file, rangeStart, contentLength, gated);
            }

            output.flush();
            client.close();

        } catch (Throwable t) {
            Log.e(TAG, "handle failed", t);
            try {
                client.close();
            } catch (IOException ignored) {
            }
        }
    }

    private File getSaveDir() {
        if (mSavePath != null) {
            return new File(mSavePath);
        }
        // fallback
        return new File("/");
    }

    private void writeNotFound(OutputStream output) throws IOException {
        String resp = "HTTP/1.1 404 Not Found\r\nConnection: close\r\n\r\n";
        output.write(resp.getBytes());
    }

    private String readRequest(InputStream input) throws IOException {
        StringBuilder sb = new StringBuilder();
        byte[] buffer = new byte[1024];
        int read;
        while ((read = input.read(buffer)) != -1) {
            sb.append(new String(buffer, 0, read, "UTF-8"));
            if (sb.indexOf("\r\n\r\n") >= 0) break;
        }
        return sb.toString();
    }

    private void sendFile(OutputStream output, File file, long start, long length, boolean gated)
            throws IOException {
        RandomAccessFile raf = new RandomAccessFile(file, "r");
        try {
            raf.seek(start);
            byte[] buffer = new byte[8192];
            long remaining = length;
            long filePos = start;
            while (remaining > 0 && mRunning.get()) {
                int toRead = (int) Math.min(buffer.length, remaining);
                if (gated && !waitForAvailable(filePos, toRead)) {
                    break; // 已停止
                }
                int read = raf.read(buffer, 0, toRead);
                if (read <= 0) break;
                output.write(buffer, 0, read);
                remaining -= read;
                filePos += read;
            }
        } finally {
            raf.close();
        }
    }

    /**
     * 本次读取区间开头还没下载的 piece 报给下载器插队（最多 4 个，约 1MB），
     * 用于播放器 seek 到文件尾读 moov / 跳转后快速拿到数据。
     */
    private void notifyNeededPieces(long rangeStart, long rangeEnd) {
        if (mAvailability == null || mPieceLength <= 0) {
            return;
        }
        long from = mFileOffset + rangeStart;
        long to = mFileOffset + rangeEnd;
        int firstPiece = (int) (from / mPieceLength);
        int lastPiece = (int) (to / mPieceLength);
        int limit = Math.min(lastPiece, firstPiece + 3);
        for (int p = firstPiece; p <= limit; p++) {
            if (!mAvailability.isPieceAvailable(p)) {
                mAvailability.onPieceNeeded(p);
            }
        }
    }

    /**
     * 阻塞直到该文件区间对应的 torrent piece 都已下载完成；已停止时返回 false。
     * 以前未下载区域是 sparse 文件里的 0，播放器会读到假数据（mp4 moov 找不到等）。
     */
    private boolean waitForAvailable(long filePos, long len) {
        long from = mFileOffset + filePos;
        long to = from + len - 1;
        int firstPiece = (int) (from / mPieceLength);
        int lastPiece = (int) (to / mPieceLength);
        while (mRunning.get()) {
            boolean allAvailable = true;
            int missingPiece = -1;
            for (int p = firstPiece; p <= lastPiece; p++) {
                if (!mAvailability.isPieceAvailable(p)) {
                    allAvailable = false;
                    missingPiece = p;
                    break;
                }
            }
            if (allAvailable) {
                return true;
            }
            // 播放器卡在这个 piece 上：让下载器插队优先下它（连带后面几个，播放器马上要读）
            for (int p = missingPiece; p <= missingPiece + 3; p++) {
                mAvailability.onPieceNeeded(p);
            }
            try {
                Thread.sleep(30);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }
}
