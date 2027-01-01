package com.orange.playerlibrary;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * 下载进度对话框：圆环 + 百分比 + 状态文字。
 *
 * 只显示真实进度（{@link #showWithRealProgress} + {@link #setProgress}）。早期版本
 * 内置「模拟百分比」（每 100ms 自增、封顶 90%），数字与实际下载无关、纯粹是假进度，
 * 已删除——调用方需自己提供真实进度来源（如 MLKit 模型目录字节数轮询）。
 */
public class DownloadProgressDialog {

    private Dialog mDialog;
    private ProgressBar mProgressBar;
    private TextView mProgressText;
    private TextView mTitleText;
    private TextView mHintText;
    private Handler mHandler;
    private int mCurrentProgress = 0;

    private com.orange.player.compose.CitrusTaskProgress mCompose;

    public DownloadProgressDialog(Context context) {
        mHandler = new Handler(Looper.getMainLooper());
        createDialog(context);
    }

    public DownloadProgressDialog(Context context, com.orange.player.compose.CitrusPlayer player) {
        mHandler = new Handler(Looper.getMainLooper());
        if (player != null) mCompose = player.createTaskProgress();
        else createDialog(context);
    }

    private void createDialog(Context context) {
        mDialog = new Dialog(context);
        mDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        mDialog.setCancelable(false);
        mDialog.setCanceledOnTouchOutside(false);

        // 使用自定义布局
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_download_progress, null);
        mTitleText = view.findViewById(R.id.tv_title);
        mProgressBar = view.findViewById(R.id.progress_bar);
        mProgressText = view.findViewById(R.id.tv_progress);
        mHintText = view.findViewById(R.id.tv_hint);

        mDialog.setContentView(view);

        // 设置对话框样式
        Window window = mDialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams params = window.getAttributes();
            params.gravity = Gravity.CENTER;
            params.dimAmount = 0.6f;
            window.setAttributes(params);
        }
    }

    /**
     * 允许用返回键取消（点击外部始终不取消：弹窗压在视频上，误触会打断任务）。
     * 默认不可取消。
     *
     * @param onCancel 取消回调；取消只关 UI，后台任务仍会跑完（调用方自行决定语义）
     */
    public void setCancelable(boolean cancelable, DialogInterface.OnCancelListener onCancel) {
        if (mCompose != null) {
            mCompose.setCancelable(cancelable, onCancel == null ? null : () -> onCancel.onCancel(null));
            return;
        }
        if (mDialog == null) {
            return;
        }
        mDialog.setCancelable(cancelable);
        mDialog.setOnCancelListener(onCancel);
    }

    /**
     * 显示对话框，使用真实进度
     */
    public void showWithRealProgress(String title) {
        showWithRealProgress(title, null);
    }

    public void showWithRealProgress(String title, String hint) {
        if (mCompose != null) { mCompose.show(title, hint); return; }
        if (mDialog == null || mDialog.isShowing()) {
            return;
        }
        if (mTitleText != null) mTitleText.setText(title);
        if (mHintText != null) mHintText.setText(hint == null ? "首次使用需要下载" : hint);
        mCurrentProgress = 0;
        updateProgress(0);
        mDialog.show();
    }

    /**
     * 设置真实进度
     */
    public void setProgress(int progress) {
        mCurrentProgress = progress;
        if (mCompose != null) { mCompose.setProgress(progress, null); return; }
        updateProgress(progress);
    }

    /** 当前进度百分比（调用方只需改状态文字时用） */
    public int getProgress() {
        return mCurrentProgress;
    }

    /**
     * 设置进度和状态文字
     */
    public void setProgress(int progress, String status) {
        if (mCompose != null) { mCurrentProgress = progress; mCompose.setProgress(progress, status); return; }
        setProgress(progress);
        if (mHintText != null && status != null) {
            mHandler.post(() -> mHintText.setText(status));
        }
    }

    private void updateProgress(int progress) {
        mHandler.post(() -> {
            if (mProgressBar != null) {
                mProgressBar.setProgress(progress);
            }
            if (mProgressText != null) {
                mProgressText.setText(progress + "%");
            }
        });
    }

    /**
     * 完成下载，显示 100% 并关闭
     */
    public void complete() {
        complete("下载完成");
    }

    /** 完成并指定提示语（非下载场景，如字幕生成/翻译） */
    public void complete(String hint) {
        if (mCompose != null) { mCompose.complete(hint); return; }
        mHandler.post(() -> {
            updateProgress(100);
            if (mHintText != null) mHintText.setText(hint);
            mHandler.postDelayed(this::dismiss, 500);
        });
    }

    /**
     * 下载失败：把原因留在屏上，点击关闭。
     *
     * <p>直接 dismiss 的话用户只看到弹窗瞬间消失，配合 toast 也容易漏看。
     * 但纯定时关闭对错误串不友好——hint 限 3 行，网络地址 + HTTP 码 + 建议
     * 这类三行文案 2.5 秒读不完，而且弹窗设了 setCancelable(false) +
     * setCanceledOnTouchOutside(false)，用户只能干等、无法提前关掉。
     *
     * <p>故改为「点击关闭 + 兜底定时」：给用户掌控权，同时保留自动关闭
     * 以免弹窗永远留在屏上（失败路径没有别的地方会 dismiss 它）。
     */
    public void fail(String error) {
        fail("下载失败", error);
    }

    /** 失败并指定标题（非下载场景） */
    public void fail(String title, String error) {
        if (mCompose != null) { mCompose.fail(title, error); return; }
        mHandler.post(() -> {
            if (mTitleText != null) mTitleText.setText(title);
            if (mProgressText != null) mProgressText.setText("!");
            if (mHintText != null) {
                mHintText.setText((error == null ? "" : error + "\n") + "（点击关闭）");
            }
            // 失败态允许点击关闭：此时后台任务已结束，不再有误触打断的风险
            if (mDialog != null && mDialog.getWindow() != null) {
                View root = mDialog.getWindow().getDecorView();
                root.setOnClickListener(v -> dismiss());
            }
            mHandler.postDelayed(this::dismiss, FAIL_DISPLAY_MS);
        });
    }

    /**
     * 失败信息兜底停留时长（毫秒）。用户点击可立即关闭，这里只保证
     * 「即使没人点也不会一直挂着」——失败路径没有其它地方会 dismiss。
     */
    private static final long FAIL_DISPLAY_MS = 15000;

    /**
     * 关闭对话框
     */
    public void dismiss() {
        if (mCompose != null) { mCompose.dismiss(); return; }
        if (mDialog != null && mDialog.isShowing()) {
            try {
                mDialog.dismiss();
            } catch (Exception e) {
                // ignore
            }
        }
    }

    public boolean isShowing() {
        if (mCompose != null) return mCompose.isShowing();
        return mDialog != null && mDialog.isShowing();
    }
}
