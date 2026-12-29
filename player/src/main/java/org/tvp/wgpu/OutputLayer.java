package org.tvp.wgpu;

import android.graphics.PixelFormat;
import android.os.Build;
import android.view.Surface;
import android.view.SurfaceControl;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import androidx.annotation.RequiresApi;
import java.util.concurrent.atomic.AtomicLong;

/** API 29+. The consumer owns each Surface until its swapchain has been destroyed. */
@RequiresApi(Build.VERSION_CODES.Q)
public final class OutputLayer implements SurfaceHolder.Callback {
    public interface Consumer {
        /** Returns whether the consumer (native) accepted ownership of the Surface. */
        boolean attach(long id, Surface surface, int width, int height);
        void revoke(long id);
    }

    /** Optional observer for the accepted output Surface; null means no Surface is active. */
    public interface Observer {
        void onOutputSurface(Surface surface);
    }

    private static final AtomicLong NEXT_ID = new AtomicLong();
    private final SurfaceView parent;
    private final Consumer consumer;
    private final Observer observer;
    private SurfaceControl child;
    private long generation;
    private int width, height;
    private float strength;
    private FrameFilter filter;
    private boolean attached;

    public OutputLayer(SurfaceView parent, Consumer consumer, Observer observer, float strength) {
        this(parent, consumer, observer);
        this.strength = strength;
    }

    public boolean changeStrength(float value) {
        strength = value;
        if (filter != null) {
            filter.changeStrength(value);
        } else if (value > 0 && child != null) {
            int w = width, h = height;
            detach();
            surfaceChanged(parent.getHolder(), PixelFormat.RGBA_8888, w, h);
        }
        return value == 0 || filter != null;
    }

    private void fallback(long id) {
        if (generation != id || child == null) return;
        strength = 0;
        int w = width, h = height;
        android.widget.Toast.makeText(parent.getContext(), "画质增强不可用，已恢复原画", android.widget.Toast.LENGTH_SHORT).show();
        detach();
        surfaceChanged(parent.getHolder(), PixelFormat.RGBA_8888, w, h);
    }

    public OutputLayer(SurfaceView parent, Consumer consumer) {
        this(parent, consumer, null);
    }

    public OutputLayer(SurfaceView parent, Consumer consumer, Observer observer) {
        this.parent = parent;
        this.consumer = consumer;
        this.observer = observer;
        parent.getHolder().addCallback(this);
    }

    @Override public void surfaceCreated(SurfaceHolder holder) {}

    @Override public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        if (child != null && width == w && height == h) return;
        detach();
        if (w <= 0 || h <= 0) return;
        width = w;
        height = h;
        child = new SurfaceControl.Builder().setName("TVP wgpu")
                .setBufferSize(w, h).setFormat(PixelFormat.RGBA_8888).build();
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            tx.reparent(child, parent.getSurfaceControl()).setLayer(child, 1).setVisibility(child, true).apply();
        }
        generation = NEXT_ID.incrementAndGet();
        final Surface display = new Surface(child);
        Surface surface = display;
        if (strength > 0) {
            long id = generation;
            try {
                filter = new FrameFilter(parent.getResources().getAssets(), surface, w, h, strength,
                    () -> parent.post(() -> fallback(id)));
                filter.start();
            } catch (RuntimeException error) {
                android.util.Log.w("KR2", "Unable to start output filter", error);
                if (filter != null) filter.getInput().release();
                else surface.release();
                fallback(id);
                return;
            }
            surface = filter.getInput();
        }
        if (!consumer.attach(generation, surface, w, h)) {
            surface.release();
            if (filter != null) {
                fallback(generation);
                return;
            }
            generation = 0;
            releaseChild();
            width = 0;
            height = 0;
            return;
        }
        attached = true;
        if (observer != null) observer.onOutputSurface(display);
    }

    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        detach();
    }

    public void detach() {
        if (child == null) return;
        long id = generation;
        generation = 0;
        if (attached && observer != null) observer.onOutputSurface(null);
        if (attached && id != 0) consumer.revoke(id);
        attached = false;
        if (filter != null) {
            filter.close();
            filter = null;
        }
        releaseChild();
        width = 0;
        height = 0;
    }

    private void releaseChild() {
        if (child == null) return;
        try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
            tx.setVisibility(child, false).reparent(child, null).apply();
        }
        child.release();
        child = null;
    }
}