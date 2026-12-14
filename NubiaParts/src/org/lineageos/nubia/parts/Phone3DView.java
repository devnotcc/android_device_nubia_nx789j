/*
 * SPDX-FileCopyrightText: The LineageOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.nubia.parts;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.opengl.GLUtils;
import android.opengl.Matrix;
import android.util.AttributeSet;
import android.view.MotionEvent;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Hardware-accelerated OpenGL ES 2.0 interactive 3D model of the REDMAGIC 10 Pro (NX789J):
 *  - Rounded-corner flat brushed-aluminum chassis (76.1 x 163.4 x 8.9 mm proportions)
 *  - Faceted Shadow/Dusk glass back with flush dual camera rings, macro lens & LED flash
 *  - Recessed cooling fan with crimson hub, 9 spinning blades, and 4-segment live RGB ring
 *  - Transparent-tech Snapdragon 8 Elite SoC die with textured emblem + micro-pins
 *  - Translucent dual-cell 7050 mAh battery outline with live charge-level fill
 *  - Accurate left rail (back view): Left Trigger, air intake vent, volume rocker,
 *    circular power button, textured red side slider, and Right Trigger
 *  - Stylized REDMAGIC "X" logo & 5-blade REDMAGIC crest with live RGB glow
 *  - Rounded edge-to-edge AMOLED front display, top 3.5mm jack, and bottom USB-C port
 */
public class Phone3DView extends GLSurfaceView {
    public static final int PART_LL = 0;
    public static final int PART_RL = 1;
    public static final int PART_FL = 2;
    public static final int PART_BL1 = 3;
    public static final int PART_BL2 = 4;
    public static final int PART_SLIDER = 5;
    public static final int PART_DISPLAY = 6;
    public static final int PART_USBC = 7;
    public static final int PART_CPU = 8;
    public static final int PART_BATTERY = 9;
    public static final int PART_COUNT = 10;

    public interface OnPartTapListener {
        void onPartTapped(int partId);
    }

    public interface OnHotspotsProjectedListener {
        void onHotspotsProjected(float[] screenX, float[] screenY, float[] visibility);
    }

    private static final float W = 0.466f;
    private static final float H = 1.000f;
    private static final float D = 0.055f;
    private static final float CORNER_R = 0.056f;

    // 3D anchor points & outward normals for all 10 interactive hotspots
    private static final float[][] HOTSPOT_POS = {
        {-W - 0.01f,  0.76f,  0.00f}, // 0: Left Trigger
        {-W - 0.01f, -0.78f,  0.00f}, // 1: Right Trigger
        {-0.265f,     0.40f,  D + 0.01f}, // 2: Cooling Fan
        { 0.240f,     0.74f,  D + 0.01f}, // 3: X Logo
        {-0.240f,    -0.80f,  D + 0.01f}, // 4: Back Logo
        {-W - 0.01f, -0.25f,  0.00f}, // 5: Side Slider
        { 0.000f,     0.08f, -D - 0.01f}, // 6: Front Display
        { 0.000f,    -H - 0.01f, 0.00f},  // 7: USB-C
        { 0.190f,     0.40f,  D + 0.01f}, // 8: Snapdragon 8 Elite CPU
        { 0.160f,    -0.18f,  D + 0.01f}, // 9: Battery anchor (right-of-center for clean leader line)
    };
    private static final float[][] HOTSPOT_NORMAL = {
        {-0.85f,  0.0f,  0.52f},
        {-0.85f,  0.0f,  0.52f},
        { 0.0f,   0.0f,  1.0f},
        { 0.0f,   0.0f,  1.0f},
        { 0.0f,   0.0f,  1.0f},
        {-0.90f,  0.0f,  0.43f},
        { 0.0f,   0.0f, -1.0f},
        { 0.0f,  -1.0f,  0.0f},
        { 0.0f,   0.0f,  1.0f},
        { 0.0f,   0.0f,  1.0f},
    };

    private final PhoneRenderer mRenderer;
    private OnPartTapListener mTapListener;
    private OnHotspotsProjectedListener mProjectListener;

    private float mDownX, mDownY;
    private float mLastX, mLastY;
    private long mDownTime;
    private boolean mDragging;

    public Phone3DView(Context context) {
        this(context, null);
    }

    public Phone3DView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setEGLContextClientVersion(2);
        setEGLConfigChooser(8, 8, 8, 8, 16, 0);
        mRenderer = new PhoneRenderer();
        setRenderer(mRenderer);
        setRenderMode(RENDERMODE_CONTINUOUSLY);
    }

    public void setOnPartTapListener(OnPartTapListener listener) {
        mTapListener = listener;
    }

    public void setOnHotspotsProjectedListener(OnHotspotsProjectedListener listener) {
        mProjectListener = listener;
        mRenderer.setProjectListener(listener);
    }

    public void updateLiveState(int[] ledColors9, int fanLevel, boolean sliderOn,
            boolean charging, boolean separationActive, int batteryLevel, String perfProfile) {
        mRenderer.updateLiveState(ledColors9, fanLevel, sliderOn,
                charging, separationActive, batteryLevel);
    }

    public void setCameraPreset(float targetYaw, float targetPitch) {
        mRenderer.animateTo(targetYaw, targetPitch);
    }

    public void setBackgroundColorRgb(int color) {
        mRenderer.setClearColor(color);
    }

    public void pulsePart(int partId) {
        mRenderer.pulsePart(partId);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX();
        float y = event.getY();
        float density = getResources().getDisplayMetrics().density;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                mDownX = mLastX = x;
                mDownY = mLastY = y;
                mDownTime = System.currentTimeMillis();
                mDragging = false;
                mRenderer.stopInertia();
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = x - mLastX;
                float dy = y - mLastY;
                if (!mDragging && Math.hypot(x - mDownX, y - mDownY) > 10f * density) {
                    mDragging = true;
                }
                if (mDragging) {
                    mRenderer.addRotation(dx * 0.42f, dy * 0.36f);
                }
                mLastX = x;
                mLastY = y;
                return true;
            case MotionEvent.ACTION_UP:
                if (!mDragging && (System.currentTimeMillis() - mDownTime) < 350L) {
                    int hit = mRenderer.hitTest(x, y, 48f * density);
                    if (hit >= 0) {
                        mRenderer.pulsePart(hit);
                        if (mTapListener != null) {
                            mTapListener.onPartTapped(hit);
                        }
                    }
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    // -------------------------------------------------------------------------
    // OpenGL ES 2.0 Renderer
    // -------------------------------------------------------------------------

    private static final class PhoneRenderer implements Renderer {
        private static final String VERT_SHADER =
                "uniform mat4 uMVP;\n" +
                "uniform mat4 uModel;\n" +
                "attribute vec3 aPos;\n" +
                "attribute vec3 aNorm;\n" +
                "varying vec3 vNorm;\n" +
                "varying vec3 vWorldPos;\n" +
                "void main() {\n" +
                "    vec4 wp = uModel * vec4(aPos, 1.0);\n" +
                "    vWorldPos = wp.xyz;\n" +
                "    vNorm = normalize(mat3(uModel) * aNorm);\n" +
                "    gl_Position = uMVP * vec4(aPos, 1.0);\n" +
                "}\n";

        private static final String FRAG_SHADER =
                "precision mediump float;\n" +
                "uniform vec4 uColor;\n" +
                "uniform float uEmissive;\n" +
                "uniform float uSpec;\n" +
                "varying vec3 vNorm;\n" +
                "varying vec3 vWorldPos;\n" +
                "void main() {\n" +
                "    if (uEmissive > 0.5) {\n" +
                "        gl_FragColor = uColor;\n" +
                "        return;\n" +
                "    }\n" +
                "    vec3 N = normalize(vNorm);\n" +
                "    vec3 V = normalize(vec3(0.0, 0.0, 3.65) - vWorldPos);\n" +
                "    vec3 L1 = normalize(vec3(1.1, 1.5, 2.5));\n" +
                "    vec3 L2 = normalize(vec3(-1.6, -0.6, 1.8));\n" +
                "    vec3 L3 = normalize(vec3(0.0, -1.8, 0.8));\n" +
                "    float d1 = max(dot(N, L1), 0.0);\n" +
                "    float d2 = max(dot(N, L2), 0.0) * 0.45;\n" +
                "    float d3 = max(dot(N, L3), 0.0) * 0.20;\n" +
                "    vec3 H1 = normalize(L1 + V);\n" +
                "    vec3 H2 = normalize(L2 + V);\n" +
                "    float spec = (pow(max(dot(N, H1), 0.0), 42.0) + pow(max(dot(N, H2), 0.0), 28.0) * 0.4) * uSpec;\n" +
                "    float rim = pow(1.0 - max(dot(N, V), 0.0), 3.2) * 0.26;\n" +
                "    vec3 lit = uColor.rgb * (0.26 + 0.74 * d1 + d2 + d3) + vec3(spec + rim * 0.65);\n" +
                "    gl_FragColor = vec4(clamp(lit, 0.0, 1.0), uColor.a);\n" +
                "}\n";

        private static final String TEX_VERT_SHADER =
                "uniform mat4 uMVP;\n" +
                "attribute vec3 aPos;\n" +
                "attribute vec2 aUV;\n" +
                "varying vec2 vUV;\n" +
                "void main() {\n" +
                "    vUV = aUV;\n" +
                "    gl_Position = uMVP * vec4(aPos, 1.0);\n" +
                "}\n";

        private static final String TEX_FRAG_SHADER =
                "precision mediump float;\n" +
                "uniform sampler2D uTex;\n" +
                "uniform float uBoost;\n" +
                "varying vec2 vUV;\n" +
                "void main() {\n" +
                "    vec4 c = texture2D(uTex, vUV);\n" +
                "    gl_FragColor = vec4(clamp(c.rgb * uBoost, 0.0, 1.0), c.a);\n" +
                "}\n";

        private int mProgram;
        private int mLocMVP, mLocModel, mLocPos, mLocNorm, mLocColor, mLocEmissive, mLocSpec;

        private int mTexProgram;
        private int mTexLocMVP, mTexLocPos, mTexLocUV, mTexLocSampler, mTexLocBoost;
        private int mCpuTexId;
        private FloatBuffer mUnitQuadPos;
        private FloatBuffer mUnitQuadUV;

        private Mesh mChassisMesh;
        private Mesh mBackGlassMesh;
        private Mesh mFrontScreenMesh;
        private Mesh mFacetMesh1;
        private Mesh mFacetMesh2;
        private Mesh mBatteryOutlineMesh;
        private Mesh mBoxMesh;
        private Mesh mCylinderMesh;
        private Mesh mDiscMesh;
        private Mesh mRingMesh;
        private Mesh mThinRingMesh;
        private Mesh mArcMesh;
        private Mesh mBladeMesh;
        private Mesh mXLogoMesh;
        private Mesh mCrestLogoMesh;

        private final float[] mProj = new float[16];
        private final float[] mView = new float[16];
        private final float[] mModel = new float[16];
        private final float[] mTemp = new float[16];
        private final float[] mMVP = new float[16];
        private final float[] mPhoneModel = new float[16];
        private final float[] mPhoneMVP = new float[16];

        private volatile int mWidth = 1, mHeight = 1;
        private volatile float mYaw = 22f;
        private volatile float mPitch = 8f;
        private volatile float mVelYaw = 0f;
        private volatile float mVelPitch = 0f;
        private volatile boolean mAnimatingCam = false;
        private volatile float mTargetYaw = 22f;
        private volatile float mTargetPitch = 8f;

        private volatile int[] mLeds = new int[9];
        private volatile int mFanLevel = 0;
        private volatile boolean mSliderOn = false;
        private volatile boolean mCharging = false;
        private volatile boolean mSeparation = false;
        private volatile int mBatteryLevel = 80;
        private volatile float mClearR = 0.07f, mClearG = 0.08f, mClearB = 0.10f;

        private volatile int mPulsePart = -1;
        private volatile long mPulseUntil = 0L;

        private float mFanAngle = 0f;
        private long mLastFrameMs = 0L;

        private final float[] mScreenX = new float[PART_COUNT];
        private final float[] mScreenY = new float[PART_COUNT];
        private final float[] mVisibility = new float[PART_COUNT];
        private volatile OnHotspotsProjectedListener mProjectListener;

        void setProjectListener(OnHotspotsProjectedListener l) {
            mProjectListener = l;
        }

        void setClearColor(int color) {
            mClearR = Color.red(color) / 255f;
            mClearG = Color.green(color) / 255f;
            mClearB = Color.blue(color) / 255f;
        }

        void updateLiveState(int[] ledColors9, int fanLevel, boolean sliderOn,
                boolean charging, boolean separationActive, int batteryLevel) {
            if (ledColors9 != null && ledColors9.length >= 9) {
                int[] copy = new int[9];
                System.arraycopy(ledColors9, 0, copy, 0, 9);
                mLeds = copy;
            }
            mFanLevel = fanLevel;
            mSliderOn = sliderOn;
            mCharging = charging;
            mSeparation = separationActive;
            mBatteryLevel = Math.max(0, Math.min(100, batteryLevel));
        }

        void stopInertia() {
            mVelYaw = 0f;
            mVelPitch = 0f;
            mAnimatingCam = false;
        }

        void addRotation(float dYaw, float dPitch) {
            mAnimatingCam = false;
            mYaw = wrapAngle(mYaw + dYaw);
            mPitch = clamp(mPitch + dPitch, -72f, 72f);
            mVelYaw = dYaw;
            mVelPitch = dPitch;
        }

        void animateTo(float yaw, float pitch) {
            mVelYaw = 0f;
            mVelPitch = 0f;
            mTargetYaw = yaw;
            mTargetPitch = clamp(pitch, -72f, 72f);
            mAnimatingCam = true;
        }

        void pulsePart(int partId) {
            mPulsePart = partId;
            mPulseUntil = System.currentTimeMillis() + 500L;
        }

        int hitTest(float tapX, float tapY, float maxRadiusPx) {
            int best = -1;
            float bestDist = maxRadiusPx;
            synchronized (mScreenX) {
                // Check compact components first (0..8), then Battery (9) as wider hit area
                for (int i = 0; i < PART_BATTERY; i++) {
                    if (mVisibility[i] < 0.08f) continue;
                    float dist = (float) Math.hypot(tapX - mScreenX[i], tapY - mScreenY[i]);
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = i;
                    }
                }
                if (best < 0 && mVisibility[PART_BATTERY] >= 0.15f) {
                    // Wide hit zone for the whole battery pack on the mid-lower back
                    float bx = mScreenX[PART_BATTERY] - maxRadiusPx * 0.9f;
                    float by = mScreenY[PART_BATTERY];
                    if (Math.abs(tapX - bx) < maxRadiusPx * 2.4f
                            && Math.abs(tapY - by) < maxRadiusPx * 2.8f) {
                        best = PART_BATTERY;
                    }
                }
            }
            return best;
        }

        @Override
        public void onSurfaceCreated(GL10 gl, EGLConfig config) {
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glEnable(GLES20.GL_BLEND);
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);

            int vs = compileShader(GLES20.GL_VERTEX_SHADER, VERT_SHADER);
            int fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAG_SHADER);
            mProgram = GLES20.glCreateProgram();
            GLES20.glAttachShader(mProgram, vs);
            GLES20.glAttachShader(mProgram, fs);
            GLES20.glLinkProgram(mProgram);

            mLocMVP = GLES20.glGetUniformLocation(mProgram, "uMVP");
            mLocModel = GLES20.glGetUniformLocation(mProgram, "uModel");
            mLocPos = GLES20.glGetAttribLocation(mProgram, "aPos");
            mLocNorm = GLES20.glGetAttribLocation(mProgram, "aNorm");
            mLocColor = GLES20.glGetUniformLocation(mProgram, "uColor");
            mLocEmissive = GLES20.glGetUniformLocation(mProgram, "uEmissive");
            mLocSpec = GLES20.glGetUniformLocation(mProgram, "uSpec");

            int tvs = compileShader(GLES20.GL_VERTEX_SHADER, TEX_VERT_SHADER);
            int tfs = compileShader(GLES20.GL_FRAGMENT_SHADER, TEX_FRAG_SHADER);
            mTexProgram = GLES20.glCreateProgram();
            GLES20.glAttachShader(mTexProgram, tvs);
            GLES20.glAttachShader(mTexProgram, tfs);
            GLES20.glLinkProgram(mTexProgram);
            mTexLocMVP = GLES20.glGetUniformLocation(mTexProgram, "uMVP");
            mTexLocPos = GLES20.glGetAttribLocation(mTexProgram, "aPos");
            mTexLocUV = GLES20.glGetAttribLocation(mTexProgram, "aUV");
            mTexLocSampler = GLES20.glGetUniformLocation(mTexProgram, "uTex");
            mTexLocBoost = GLES20.glGetUniformLocation(mTexProgram, "uBoost");

            mCpuTexId = createSnapdragonTexture();
            mUnitQuadPos = Mesh.toBuf(new float[]{
                -1,-1,0,  1,-1,0,  1, 1,0,
                -1,-1,0,  1, 1,0, -1, 1,0
            });
            mUnitQuadUV = Mesh.toBuf(new float[]{
                0,1,  1,1,  1,0,
                0,1,  1,0,  0,0
            });

            mChassisMesh = buildRoundedPrismMesh(W, H, D, CORNER_R, 10);
            mBackGlassMesh = buildRoundedPlateMesh(W - 0.015f, H - 0.015f, CORNER_R * 0.85f, 10, 1f);
            mFrontScreenMesh = buildRoundedPlateMesh(W - 0.014f, H - 0.014f, CORNER_R * 0.85f, 10, -1f);

            mFacetMesh1 = buildQuadMesh(
                    -W + 0.02f,  0.96f,  W - 0.02f,  0.34f,
                     W - 0.02f, -0.08f, -W + 0.02f,  0.54f);
            mFacetMesh2 = buildQuadMesh(
                    -W + 0.02f,  0.04f,  W - 0.02f, -0.58f,
                     W - 0.02f, -0.94f, -W + 0.02f, -0.34f);

            // Sleek rounded-rectangle outline for the 7050 mAh dual-cell battery pack
            mBatteryOutlineMesh = buildRoundedRectStrokeMesh(0.375f, 0.395f, 0.038f, 0.009f, 8);

            mBoxMesh = buildBoxMesh();
            mCylinderMesh = buildCylinderMesh(24);
            mDiscMesh = buildDiscMesh(36);
            mRingMesh = buildArcMesh(0.76f, 1.0f, 0f, 360f, 36);
            mThinRingMesh = buildArcMesh(0.88f, 1.0f, 0f, 360f, 36);
            mArcMesh = buildArcMesh(0.79f, 1.0f, 0f, 84f, 14);
            mBladeMesh = buildFanBladeMesh();
            mXLogoMesh = buildRedMagicXMesh();
            mCrestLogoMesh = buildRedMagicCrestMesh();
            mLastFrameMs = System.currentTimeMillis();
        }

        @Override
        public void onSurfaceChanged(GL10 gl, int width, int height) {
            mWidth = Math.max(1, width);
            mHeight = Math.max(1, height);
            GLES20.glViewport(0, 0, mWidth, mHeight);
            float aspect = (float) mWidth / (float) mHeight;
            Matrix.perspectiveM(mProj, 0, 38f, aspect, 0.5f, 20f);
            Matrix.setLookAtM(mView, 0, 0f, 0f, 3.68f, 0f, 0f, 0f, 0f, 1f, 0f);
        }

        @Override
        public void onDrawFrame(GL10 gl) {
            long now = System.currentTimeMillis();
            float dt = Math.min(0.05f, Math.max(0.001f, (now - mLastFrameMs) / 1000f));
            mLastFrameMs = now;

            if (mAnimatingCam) {
                float dYaw = shortestAngleDiff(mYaw, mTargetYaw);
                float dPitch = mTargetPitch - mPitch;
                mYaw = wrapAngle(mYaw + dYaw * Math.min(1f, dt * 8.5f));
                mPitch = clamp(mPitch + dPitch * Math.min(1f, dt * 8.5f), -72f, 72f);
                if (Math.abs(dYaw) < 0.25f && Math.abs(dPitch) < 0.25f) {
                    mYaw = mTargetYaw;
                    mPitch = mTargetPitch;
                    mAnimatingCam = false;
                }
            } else {
                if (Math.abs(mVelYaw) > 0.02f || Math.abs(mVelPitch) > 0.02f) {
                    mYaw = wrapAngle(mYaw + mVelYaw);
                    mPitch = clamp(mPitch + mVelPitch, -72f, 72f);
                    float damp = (float) Math.pow(0.88, dt * 60f);
                    mVelYaw *= damp;
                    mVelPitch *= damp;
                }
            }

            int fanLv = mFanLevel;
            if (fanLv > 0) {
                float degPerSec = 260f + fanLv * 240f;
                mFanAngle = (mFanAngle + degPerSec * dt) % 360f;
            }

            GLES20.glClearColor(mClearR, mClearG, mClearB, 1f);
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
            GLES20.glUseProgram(mProgram);

            Matrix.setIdentityM(mPhoneModel, 0);
            Matrix.rotateM(mPhoneModel, 0, mPitch, 1f, 0f, 0f);
            Matrix.rotateM(mPhoneModel, 0, mYaw, 0f, 1f, 0f);
            Matrix.multiplyMM(mTemp, 0, mView, 0, mPhoneModel, 0);
            Matrix.multiplyMM(mPhoneMVP, 0, mProj, 0, mTemp, 0);

            int[] leds = mLeds;
            boolean pulsing = now < mPulseUntil;

            // 1. Rounded-corner brushed gunmetal aluminum chassis
            Matrix.setIdentityM(mModel, 0);
            drawMesh(mChassisMesh, 0.27f, 0.29f, 0.33f, 1f, 0f, 0.78f);

            // Antenna line breaks on both side rails
            for (float sy : new float[]{0.87f, -0.87f}) {
                drawBox(-W - 0.001f, sy, 0f, 0.002f, 0.006f, D * 0.85f,
                        0.12f, 0.13f, 0.15f, 1f, 0f, 0.1f);
                drawBox(W + 0.001f, sy, 0f, 0.002f, 0.006f, D * 0.85f,
                        0.12f, 0.13f, 0.15f, 1f, 0f, 0.1f);
            }

            // 2. Flat Shadow/Dusk Back Glass (+Z)
            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, 0f, 0f, D + 0.0015f);
            drawMesh(mBackGlassMesh, 0.068f, 0.072f, 0.086f, 1f, 0f, 0.90f);

            // Diagonal geometric glass facets
            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, 0f, 0f, D + 0.0022f);
            drawMesh(mFacetMesh1, 0.115f, 0.122f, 0.142f, 0.34f, 0f, 0.95f);
            drawMesh(mFacetMesh2, 0.048f, 0.052f, 0.062f, 0.38f, 0f, 0.85f);

            // 3. Whole Battery Pack X-Ray Outline (mid-lower back, x=0, y=-0.18)
            drawBatteryOutline(0.0f, -0.18f, D + 0.0032f, pulsing && mPulsePart == PART_BATTERY);

            // 4. Snapdragon 8 Elite SoC Chip Package (upper-right below X Logo: x=+0.19, y=+0.40)
            drawSnapdragonChip(0.19f, 0.40f, D + 0.0038f, pulsing && mPulsePart == PART_CPU);

            // 5. Flush Dual Rear Cameras + Macro Lens + Dual-Tone LED Flash
            drawCameraLens(-0.265f, 0.83f, D + 0.004f, 0.106f);
            drawCameraLens(-0.265f, 0.62f, D + 0.004f, 0.106f);
            drawRing(-0.015f, 0.83f, D + 0.004f, 0.036f, 0.36f, 0.38f, 0.42f, 1f, 0f, 0.7f);
            drawDisc(-0.015f, 0.83f, D + 0.005f, 0.029f, 0.92f, 0.88f, 0.76f, 1f, 0.15f, 0.4f);
            drawCameraLens(-0.015f, 0.62f, D + 0.004f, 0.038f);

            // 6. Cooling Fan (FL) at (-0.265, +0.40) with crimson hub & 4-arc RGB ring
            float fanX = -0.265f, fanY = 0.40f, fanZ = D + 0.004f, fanR = 0.102f;
            drawRing(fanX, fanY, fanZ, fanR * 1.07f, 0.38f, 0.40f, 0.45f, 1f, 0f, 0.88f);
            drawDisc(fanX, fanY, fanZ + 0.001f, fanR * 0.96f, 0.025f, 0.028f, 0.036f, 1f, 0f, 0.2f);
            for (int b = 0; b < 9; b++) {
                float ang = mFanAngle + b * 40f;
                drawBlade(fanX, fanY, fanZ + 0.003f, fanR * 0.82f, ang,
                        fanLv > 0 ? 0.48f : 0.28f,
                        fanLv > 0 ? 0.52f : 0.30f,
                        fanLv > 0 ? 0.58f : 0.34f);
            }
            drawDisc(fanX, fanY, fanZ + 0.005f, fanR * 0.27f, 0.82f, 0.08f, 0.12f, 1f, 0.12f, 0.8f);
            drawThinRing(fanX, fanY, fanZ + 0.006f, fanR * 0.29f, 0.35f, 0.36f, 0.40f, 1f, 0f, 0.8f);
            for (int s = 0; s < 4; s++) {
                int c = leds[2 + s];
                boolean hi = pulsing && mPulsePart == PART_FL;
                drawGlowingArc(fanX, fanY, fanZ + 0.007f, fanR * 0.96f, s * 90f, c, hi);
            }

            // 7. X Logo (BL1) & REDMAGIC Crest (BL2)
            drawCustomEmblem(mXLogoMesh, 0.24f, 0.74f, D + 0.005f, 0.112f,
                    leds[6], pulsing && mPulsePart == PART_BL1);
            drawCustomEmblem(mCrestLogoMesh, -0.24f, -0.80f, D + 0.005f, 0.100f,
                    leds[7], pulsing && mPulsePart == PART_BL2);

            // 8. LEFT RAIL (x = -W, back view): LL, Air Vent, Volume, Round Power, Red Slider, RL
            drawBox(-W - 0.002f, 0.76f, 0f, 0.003f, 0.125f, 0.028f,
                    0.18f, 0.20f, 0.23f, 1f, 0f, 0.6f);
            drawLedStrip(-W - 0.006f, 0.76f, 0.006f, 0.003f, 0.095f, 0.009f,
                    leds[0], pulsing && mPulsePart == PART_LL);

            drawBox(-W - 0.002f, 0.46f, 0f, 0.003f, 0.088f, 0.017f,
                    0.38f, 0.40f, 0.44f, 1f, 0f, 0.8f);
            drawBox(-W - 0.004f, 0.46f, 0f, 0.002f, 0.076f, 0.011f,
                    0.02f, 0.02f, 0.03f, 1f, 0f, 0.1f);

            drawBox(-W - 0.006f, 0.18f, 0f, 0.006f, 0.115f, 0.014f,
                    0.34f, 0.36f, 0.40f, 1f, 0f, 0.85f);

            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, -W - 0.005f, -0.04f, 0f);
            Matrix.rotateM(mModel, 0, 90f, 0f, 0f, 1f);
            Matrix.scaleM(mModel, 0, 0.032f, 0.011f, 0.032f);
            drawMesh(mCylinderMesh, 0.38f, 0.40f, 0.45f, 1f, 0f, 0.90f);

            float sliderY = -0.25f + (mSliderOn ? 0.020f : -0.020f);
            drawBox(-W - 0.002f, -0.25f, 0f, 0.003f, 0.076f, 0.019f,
                    0.07f, 0.07f, 0.09f, 1f, 0f, 0.2f);
            boolean hiSlider = pulsing && mPulsePart == PART_SLIDER;
            float sr = hiSlider ? 1.0f : (mSliderOn ? 0.96f : 0.84f);
            float sg = hiSlider ? 0.35f : 0.11f;
            float sb = hiSlider ? 0.35f : 0.13f;
            drawBox(-W - 0.010f, sliderY, 0f, 0.009f, 0.040f, 0.015f,
                    sr, sg, sb, 1f, mSliderOn ? 0.22f : 0f, 0.65f);
            for (int g = -2; g <= 2; g++) {
                drawBox(-W - 0.0195f, sliderY + g * 0.013f, 0f, 0.001f, 0.003f, 0.013f,
                        0.32f, 0.04f, 0.05f, 1f, 0f, 0.2f);
            }

            drawBox(-W - 0.002f, -0.78f, 0f, 0.003f, 0.125f, 0.028f,
                    0.18f, 0.20f, 0.23f, 1f, 0f, 0.6f);
            drawLedStrip(-W - 0.006f, -0.78f, 0.006f, 0.003f, 0.095f, 0.009f,
                    leds[1], pulsing && mPulsePart == PART_RL);

            // 9. RIGHT RAIL (opposing Air Exhaust Vent)
            drawBox(W + 0.002f, 0.46f, 0f, 0.003f, 0.088f, 0.017f,
                    0.38f, 0.40f, 0.44f, 1f, 0f, 0.8f);
            drawBox(W + 0.004f, 0.46f, 0f, 0.002f, 0.076f, 0.011f,
                    0.02f, 0.02f, 0.03f, 1f, 0f, 0.1f);

            // 10. TOP EDGE (3.5mm jack, top speaker, IR blaster)
            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, -0.26f, H + 0.002f, 0f);
            Matrix.scaleM(mModel, 0, 0.024f, 0.004f, 0.024f);
            drawMesh(mCylinderMesh, 0.04f, 0.04f, 0.05f, 1f, 0f, 0.4f);
            drawBox(0.18f, H + 0.002f, 0f, 0.075f, 0.002f, 0.010f,
                    0.03f, 0.03f, 0.04f, 1f, 0f, 0.1f);
            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, 0.02f, H + 0.002f, 0f);
            Matrix.scaleM(mModel, 0, 0.013f, 0.003f, 0.013f);
            drawMesh(mCylinderMesh, 0.08f, 0.05f, 0.10f, 1f, 0f, 0.7f);

            // 11. BOTTOM EDGE (SIM tray, USB-C port, speaker grille)
            drawBox(-0.22f, -H - 0.002f, 0f, 0.085f, 0.002f, 0.018f,
                    0.22f, 0.24f, 0.28f, 1f, 0f, 0.5f);
            drawBox(0f, -H - 0.002f, 0f, 0.088f, 0.004f, 0.023f,
                    0.36f, 0.38f, 0.42f, 1f, 0f, 0.7f);
            drawBox(0f, -H - 0.005f, 0f, 0.074f, 0.003f, 0.016f,
                    0.03f, 0.03f, 0.04f, 1f, 0f, 0.1f);
            int usbCol = mSeparation ? 0x00E5FF : (mCharging ? 0x00E676 : 0x5A6472);
            if (pulsing && mPulsePart == PART_USBC) usbCol = 0xFFFFFF;
            boolean usbEmissive = mSeparation || mCharging || (pulsing && mPulsePart == PART_USBC);
            drawBox(0f, -H - 0.008f, 0f, 0.058f, 0.0025f, 0.008f,
                    Color.red(usbCol) / 255f, Color.green(usbCol) / 255f, Color.blue(usbCol) / 255f,
                    1f, usbEmissive ? 1f : 0f, 0.4f);
            drawBox(0.24f, -H - 0.002f, 0f, 0.080f, 0.002f, 0.012f,
                    0.03f, 0.03f, 0.04f, 1f, 0f, 0.1f);

            // 12. FRONT AMOLED DISPLAY (-Z)
            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, 0f, 0f, -D - 0.0015f);
            drawMesh(mFrontScreenMesh, 0.022f, 0.026f, 0.034f, 1f, 0f, 0.95f);
            boolean hiDisp = pulsing && mPulsePart == PART_DISPLAY;
            float aodAlpha = hiDisp ? 0.95f : 0.48f;
            drawBox(-0.055f, 0.36f, -D - 0.004f, 0.075f, 0.015f, 0.001f,
                    0.55f, 0.85f, 1.0f, aodAlpha, 1f, 0f);
            drawBox( 0.055f, 0.36f, -D - 0.004f, 0.075f, 0.015f, 0.001f,
                    0.55f, 0.85f, 1.0f, aodAlpha, 1f, 0f);
            drawBox( 0.000f, 0.29f, -D - 0.004f, 0.130f, 0.007f, 0.001f,
                    0.45f, 0.62f, 0.78f, aodAlpha * 0.7f, 1f, 0f);
            drawRingBackFacing(0f, -0.58f, -D - 0.004f, 0.062f,
                    0.35f, 0.80f, 1.0f, aodAlpha, 1f);

            projectHotspots();
        }

        private void drawBatteryOutline(float cx, float cy, float cz, boolean highlight) {
            float br = highlight ? 0.78f : (mSeparation ? 0.32f : (mCharging ? 0.24f : 0.42f));
            float bg = highlight ? 0.92f : (mSeparation ? 0.76f : (mCharging ? 0.76f : 0.47f));
            float bb = highlight ? 1.00f : (mSeparation ? 0.88f : (mCharging ? 0.50f : 0.56f));
            float ba = highlight ? 0.85f : (mSeparation || mCharging ? 0.62f : 0.42f);

            // Subtle translucent battery cell interior fill scaled by live battery level
            float frac = Math.max(0.05f, mBatteryLevel / 100f);
            float maxHalfH = 0.375f;
            float fillH = maxHalfH * frac;
            float fillCy = (cy - maxHalfH) + fillH;
            drawBox(cx, fillCy, cz - 0.0004f, 0.355f, fillH, 0.0003f,
                    br, bg, bb, highlight ? 0.18f : 0.085f, 1f, 0f);

            // Outer sleek rounded-rectangle titanium outline
            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, cx, cy, cz);
            drawMesh(mBatteryOutlineMesh, br, bg, bb, ba, 1f, 0f);

            // Top battery terminal tab
            drawBox(cx, cy + 0.402f, cz, 0.095f, 0.011f, 0.0005f,
                    br, bg, bb, ba * 0.9f, 1f, 0f);

            // Dual-cell subtle vertical center seam (REDMAGIC 10 Pro uses a dual-cell pack)
            drawBox(cx, cy, cz, 0.0035f, 0.365f, 0.0004f,
                    br, bg, bb, ba * 0.45f, 1f, 0f);
        }

        private void drawSnapdragonChip(float cx, float cy, float cz, boolean highlight) {
            float half = 0.115f;
            // Subtle metallic IC package pins along all 4 sides
            float pinCol = highlight ? 0.85f : 0.46f;
            for (int i = -3; i <= 3; i++) {
                float off = i * 0.026f;
                drawBox(cx + off, cy + half + 0.008f, cz, 0.005f, 0.008f, 0.0006f,
                        pinCol, pinCol + 0.02f, pinCol + 0.06f, 0.72f, 1f, 0f);
                drawBox(cx + off, cy - half - 0.008f, cz, 0.005f, 0.008f, 0.0006f,
                        pinCol, pinCol + 0.02f, pinCol + 0.06f, 0.72f, 1f, 0f);
                drawBox(cx - half - 0.008f, cy + off, cz, 0.008f, 0.005f, 0.0006f,
                        pinCol, pinCol + 0.02f, pinCol + 0.06f, 0.72f, 1f, 0f);
                drawBox(cx + half + 0.008f, cy + off, cz, 0.008f, 0.005f, 0.0006f,
                        pinCol, pinCol + 0.02f, pinCol + 0.06f, 0.72f, 1f, 0f);
            }

            // Textured Snapdragon 8 Elite silicon die quad
            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, cx, cy, cz + 0.0008f);
            Matrix.scaleM(mModel, 0, half, half, 1f);
            float[] worldModel = new float[16];
            Matrix.multiplyMM(worldModel, 0, mPhoneModel, 0, mModel, 0);
            Matrix.multiplyMM(mTemp, 0, mView, 0, worldModel, 0);
            Matrix.multiplyMM(mMVP, 0, mProj, 0, mTemp, 0);

            GLES20.glUseProgram(mTexProgram);
            GLES20.glUniformMatrix4fv(mTexLocMVP, 1, false, mMVP, 0);
            GLES20.glUniform1f(mTexLocBoost, highlight ? 1.45f : 1.0f);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mCpuTexId);
            GLES20.glUniform1i(mTexLocSampler, 0);

            mUnitQuadPos.position(0);
            GLES20.glEnableVertexAttribArray(mTexLocPos);
            GLES20.glVertexAttribPointer(mTexLocPos, 3, GLES20.GL_FLOAT, false, 0, mUnitQuadPos);

            mUnitQuadUV.position(0);
            GLES20.glEnableVertexAttribArray(mTexLocUV);
            GLES20.glVertexAttribPointer(mTexLocUV, 2, GLES20.GL_FLOAT, false, 0, mUnitQuadUV);

            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 6);

            GLES20.glDisableVertexAttribArray(mTexLocPos);
            GLES20.glDisableVertexAttribArray(mTexLocUV);
            // Restore main lit shader
            GLES20.glUseProgram(mProgram);
        }

        private static int createSnapdragonTexture() {
            int sz = 512;
            Bitmap bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);

            // Brushed dark gunmetal silicon substrate (matches phone glass/titanium palette)
            Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
            bg.setShader(new LinearGradient(0, 0, sz, sz,
                    0xFF1F232B, 0xFF12151B, Shader.TileMode.CLAMP));
            RectF outer = new RectF(10, 10, sz - 10, sz - 10);
            c.drawRoundRect(outer, 34, 34, bg);

            // Machined silver-titanium outer border & inner bezel
            Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
            border.setStyle(Paint.Style.STROKE);
            border.setStrokeWidth(10);
            border.setColor(0xFF7B8596);
            c.drawRoundRect(outer, 34, 34, border);

            Paint innerBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
            innerBorder.setStyle(Paint.Style.STROKE);
            innerBorder.setStrokeWidth(4);
            innerBorder.setColor(0x669AA6B8);
            c.drawRoundRect(new RectF(30, 30, sz - 30, sz - 30), 22, 22, innerBorder);

            // Stylized Snapdragon fireball / "S" emblem (top-center, metallic silver-titanium)
            Paint emblem = new Paint(Paint.ANTI_ALIAS_FLAG);
            emblem.setStyle(Paint.Style.STROKE);
            emblem.setStrokeWidth(16);
            emblem.setStrokeCap(Paint.Cap.ROUND);
            emblem.setColor(0xFFD5DCE8);
            // Outer fireball ring arc + inner S-swoosh
            c.drawArc(new RectF(186, 56, 326, 196), -40, 290, false, emblem);
            Path sPath = new Path();
            sPath.moveTo(282, 92);
            sPath.cubicTo(220, 82, 214, 134, 256, 134);
            sPath.cubicTo(298, 134, 294, 178, 232, 168);
            emblem.setStrokeWidth(14);
            c.drawPath(sPath, emblem);

            // "Snapdragon" label
            Paint txtSmall = new Paint(Paint.ANTI_ALIAS_FLAG);
            txtSmall.setColor(0xFFB4BECE);
            txtSmall.setTextAlign(Paint.Align.CENTER);
            txtSmall.setTextSize(46);
            txtSmall.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            c.drawText("Snapdragon", sz * 0.5f, 272, txtSmall);

            // Bold "8" + "ELITE" in crisp silver-white
            Paint txtBig = new Paint(Paint.ANTI_ALIAS_FLAG);
            txtBig.setColor(0xFFF0F4FA);
            txtBig.setTextAlign(Paint.Align.CENTER);
            txtBig.setTextSize(108);
            txtBig.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            c.drawText("8", sz * 0.5f, 378, txtBig);

            Paint txtElite = new Paint(Paint.ANTI_ALIAS_FLAG);
            txtElite.setColor(0xFFC8D2E2);
            txtElite.setTextAlign(Paint.Align.CENTER);
            txtElite.setTextSize(54);
            txtElite.setLetterSpacing(0.18f);
            txtElite.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
            c.drawText("ELITE", sz * 0.5f, 446, txtElite);

            int[] tex = new int[1];
            GLES20.glGenTextures(1, tex, 0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0);
            bmp.recycle();
            return tex[0];
        }

        private void projectHotspots() {
            float[] pt = new float[4];
            float[] clip = new float[4];
            float[] normIn = new float[4];
            float[] normOut = new float[4];

            synchronized (mScreenX) {
                for (int i = 0; i < PART_COUNT; i++) {
                    pt[0] = HOTSPOT_POS[i][0];
                    pt[1] = HOTSPOT_POS[i][1];
                    pt[2] = HOTSPOT_POS[i][2];
                    pt[3] = 1f;
                    Matrix.multiplyMV(clip, 0, mPhoneMVP, 0, pt, 0);
                    if (clip[3] != 0f) {
                        float ndcX = clip[0] / clip[3];
                        float ndcY = clip[1] / clip[3];
                        mScreenX[i] = (ndcX * 0.5f + 0.5f) * mWidth;
                        mScreenY[i] = (0.5f - ndcY * 0.5f) * mHeight;
                    }
                    normIn[0] = HOTSPOT_NORMAL[i][0];
                    normIn[1] = HOTSPOT_NORMAL[i][1];
                    normIn[2] = HOTSPOT_NORMAL[i][2];
                    normIn[3] = 0f;
                    Matrix.multiplyMV(normOut, 0, mPhoneModel, 0, normIn, 0);
                    mVisibility[i] = clamp((normOut[2] + 0.12f) / 0.55f, 0f, 1f);
                }
            }
            OnHotspotsProjectedListener l = mProjectListener;
            if (l != null) {
                float[] sx = new float[PART_COUNT];
                float[] sy = new float[PART_COUNT];
                float[] sv = new float[PART_COUNT];
                synchronized (mScreenX) {
                    System.arraycopy(mScreenX, 0, sx, 0, PART_COUNT);
                    System.arraycopy(mScreenY, 0, sy, 0, PART_COUNT);
                    System.arraycopy(mVisibility, 0, sv, 0, PART_COUNT);
                }
                l.onHotspotsProjected(sx, sy, sv);
            }
        }

        private void drawCameraLens(float cx, float cy, float cz, float r) {
            drawRing(cx, cy, cz, r, 0.36f, 0.38f, 0.44f, 1f, 0f, 0.90f);
            drawThinRing(cx, cy, cz + 0.001f, r * 0.78f, 0.22f, 0.24f, 0.28f, 1f, 0f, 0.85f);
            drawDisc(cx, cy, cz + 0.001f, r * 0.84f, 0.025f, 0.030f, 0.042f, 1f, 0f, 0.95f);
            drawDisc(cx, cy, cz + 0.0025f, r * 0.44f, 0.055f, 0.095f, 0.175f, 1f, 0f, 0.98f);
            drawDisc(cx + r * 0.16f, cy + r * 0.16f, cz + 0.0035f, r * 0.10f,
                    0.55f, 0.70f, 0.92f, 0.55f, 1f, 0f);
        }

        private void drawCustomEmblem(Mesh mesh, float cx, float cy, float cz, float scale,
                int colorRgb, boolean highlight) {
            boolean on = colorRgb != 0 || highlight;
            float r = highlight ? 1f : (on ? Color.red(colorRgb) / 255f : 0.30f);
            float g = highlight ? 1f : (on ? Color.green(colorRgb) / 255f : 0.32f);
            float b = highlight ? 1f : (on ? Color.blue(colorRgb) / 255f : 0.36f);
            float em = on ? 1f : 0f;

            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, cx, cy, cz);
            Matrix.scaleM(mModel, 0, scale, scale, 1f);
            drawMesh(mesh, r, g, b, 1f, em, 0.5f);

            if (on) {
                Matrix.setIdentityM(mModel, 0);
                Matrix.translateM(mModel, 0, cx, cy, cz + 0.0015f);
                Matrix.scaleM(mModel, 0, scale * 1.18f, scale * 1.18f, 1f);
                drawMesh(mesh, r, g, b, 0.28f, 1f, 0f);
            }
        }

        private void drawLedStrip(float cx, float cy, float cz, float sx, float sy, float sz,
                int colorRgb, boolean highlight) {
            boolean on = colorRgb != 0 || highlight;
            float r = highlight ? 1f : (on ? Color.red(colorRgb) / 255f : 0.25f);
            float g = highlight ? 1f : (on ? Color.green(colorRgb) / 255f : 0.27f);
            float b = highlight ? 1f : (on ? Color.blue(colorRgb) / 255f : 0.32f);
            drawBox(cx, cy, cz, sx, sy, sz, r, g, b, 1f, on ? 1f : 0f, 0.4f);
            if (on) {
                drawBox(cx - 0.003f, cy, cz, sx * 1.8f, sy * 1.15f, sz * 1.8f,
                        r, g, b, 0.30f, 1f, 0f);
            }
        }

        private void drawGlowingArc(float cx, float cy, float cz, float radius, float startDeg,
                int colorRgb, boolean highlight) {
            boolean on = colorRgb != 0 || highlight;
            float r = highlight ? 1f : (on ? Color.red(colorRgb) / 255f : 0.18f);
            float g = highlight ? 1f : (on ? Color.green(colorRgb) / 255f : 0.20f);
            float b = highlight ? 1f : (on ? Color.blue(colorRgb) / 255f : 0.24f);

            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, cx, cy, cz);
            Matrix.rotateM(mModel, 0, startDeg, 0f, 0f, 1f);
            Matrix.scaleM(mModel, 0, radius, radius, 1f);
            drawMesh(mArcMesh, r, g, b, 1f, on ? 1f : 0f, 0.3f);

            if (on) {
                Matrix.setIdentityM(mModel, 0);
                Matrix.translateM(mModel, 0, cx, cy, cz + 0.0015f);
                Matrix.rotateM(mModel, 0, startDeg, 0f, 0f, 1f);
                Matrix.scaleM(mModel, 0, radius * 1.11f, radius * 1.11f, 1f);
                drawMesh(mArcMesh, r, g, b, 0.28f, 1f, 0f);
            }
        }

        private void drawBlade(float cx, float cy, float cz, float radius, float deg,
                float r, float g, float b) {
            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, cx, cy, cz);
            Matrix.rotateM(mModel, 0, deg, 0f, 0f, 1f);
            Matrix.scaleM(mModel, 0, radius, radius, 1f);
            drawMesh(mBladeMesh, r, g, b, 1f, 0f, 0.7f);
        }

        private void drawBox(float cx, float cy, float cz, float sx, float sy, float sz,
                float r, float g, float b, float a, float emissive, float spec) {
            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, cx, cy, cz);
            Matrix.scaleM(mModel, 0, sx, sy, sz);
            drawMesh(mBoxMesh, r, g, b, a, emissive, spec);
        }

        private void drawDisc(float cx, float cy, float cz, float radius,
                float r, float g, float b, float a, float emissive, float spec) {
            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, cx, cy, cz);
            Matrix.scaleM(mModel, 0, radius, radius, 1f);
            drawMesh(mDiscMesh, r, g, b, a, emissive, spec);
        }

        private void drawRing(float cx, float cy, float cz, float radius,
                float r, float g, float b, float a, float emissive, float spec) {
            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, cx, cy, cz);
            Matrix.scaleM(mModel, 0, radius, radius, 1f);
            drawMesh(mRingMesh, r, g, b, a, emissive, spec);
        }

        private void drawThinRing(float cx, float cy, float cz, float radius,
                float r, float g, float b, float a, float emissive, float spec) {
            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, cx, cy, cz);
            Matrix.scaleM(mModel, 0, radius, radius, 1f);
            drawMesh(mThinRingMesh, r, g, b, a, emissive, spec);
        }

        private void drawRingBackFacing(float cx, float cy, float cz, float radius,
                float r, float g, float b, float a, float emissive) {
            Matrix.setIdentityM(mModel, 0);
            Matrix.translateM(mModel, 0, cx, cy, cz);
            Matrix.rotateM(mModel, 0, 180f, 0f, 1f, 0f);
            Matrix.scaleM(mModel, 0, radius, radius, 1f);
            drawMesh(mThinRingMesh, r, g, b, a, emissive, 0f);
        }

        private void drawMesh(Mesh mesh, float r, float g, float b, float a,
                float emissive, float spec) {
            float[] worldModel = new float[16];
            Matrix.multiplyMM(worldModel, 0, mPhoneModel, 0, mModel, 0);
            Matrix.multiplyMM(mTemp, 0, mView, 0, worldModel, 0);
            Matrix.multiplyMM(mMVP, 0, mProj, 0, mTemp, 0);

            GLES20.glUniformMatrix4fv(mLocModel, 1, false, worldModel, 0);
            GLES20.glUniformMatrix4fv(mLocMVP, 1, false, mMVP, 0);
            GLES20.glUniform4f(mLocColor, r, g, b, a);
            GLES20.glUniform1f(mLocEmissive, emissive);
            GLES20.glUniform1f(mLocSpec, spec);

            mesh.posBuf.position(0);
            GLES20.glEnableVertexAttribArray(mLocPos);
            GLES20.glVertexAttribPointer(mLocPos, 3, GLES20.GL_FLOAT, false, 0, mesh.posBuf);

            mesh.normBuf.position(0);
            GLES20.glEnableVertexAttribArray(mLocNorm);
            GLES20.glVertexAttribPointer(mLocNorm, 3, GLES20.GL_FLOAT, false, 0, mesh.normBuf);

            GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.vertexCount);

            GLES20.glDisableVertexAttribArray(mLocPos);
            GLES20.glDisableVertexAttribArray(mLocNorm);
        }

        private static int compileShader(int type, String src) {
            int s = GLES20.glCreateShader(type);
            GLES20.glShaderSource(s, src);
            GLES20.glCompileShader(s);
            return s;
        }

        private static float wrapAngle(float a) {
            a %= 360f;
            if (a > 180f) a -= 360f;
            if (a < -180f) a += 360f;
            return a;
        }

        private static float shortestAngleDiff(float from, float to) {
            float d = (to - from) % 360f;
            if (d > 180f) d -= 360f;
            if (d < -180f) d += 360f;
            return d;
        }

        private static float clamp(float v, float lo, float hi) {
            return Math.max(lo, Math.min(hi, v));
        }

        // ---- Procedural 3D Geometry Builders ----

        private static final class Mesh {
            final FloatBuffer posBuf;
            final FloatBuffer normBuf;
            final int vertexCount;

            Mesh(float[] pos, float[] norm) {
                posBuf = toBuf(pos);
                normBuf = toBuf(norm);
                vertexCount = pos.length / 3;
            }

            static FloatBuffer toBuf(float[] a) {
                FloatBuffer fb = ByteBuffer.allocateDirect(a.length * 4)
                        .order(ByteOrder.nativeOrder()).asFloatBuffer();
                fb.put(a).position(0);
                return fb;
            }
        }

        private static float[][] roundedRectContour(float hw, float hh, float r, int cornerSegs) {
            int total = 4 * (cornerSegs + 1);
            float[][] pts = new float[total][2];
            float[][] centers = {
                { hw - r,  hh - r},
                {-hw + r,  hh - r},
                {-hw + r, -hh + r},
                { hw - r, -hh + r},
            };
            int idx = 0;
            for (int c = 0; c < 4; c++) {
                double baseDeg = c * 90.0;
                for (int s = 0; s <= cornerSegs; s++) {
                    double rad = Math.toRadians(baseDeg + 90.0 * s / cornerSegs);
                    pts[idx][0] = centers[c][0] + (float) Math.cos(rad) * r;
                    pts[idx][1] = centers[c][1] + (float) Math.sin(rad) * r;
                    idx++;
                }
            }
            return pts;
        }

        private static Mesh buildRoundedRectStrokeMesh(float hw, float hh, float r, float thick,
                int cornerSegs) {
            float[][] outer = roundedRectContour(hw, hh, r, cornerSegs);
            float[][] inner = roundedRectContour(hw - thick, hh - thick, Math.max(0.005f, r - thick), cornerSegs);
            int n = outer.length;
            float[] p = new float[n * 18];
            float[] nm = new float[n * 18];
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                int o = i * 18;
                p[o]=inner[i][0];   p[o+1]=inner[i][1];  p[o+2]=0;
                p[o+3]=outer[i][0]; p[o+4]=outer[i][1];  p[o+5]=0;
                p[o+6]=outer[j][0]; p[o+7]=outer[j][1];  p[o+8]=0;
                p[o+9]=inner[i][0]; p[o+10]=inner[i][1]; p[o+11]=0;
                p[o+12]=outer[j][0];p[o+13]=outer[j][1]; p[o+14]=0;
                p[o+15]=inner[j][0];p[o+16]=inner[j][1]; p[o+17]=0;
                for (int k = 2; k < 18; k += 3) nm[o + k] = 1f;
            }
            return new Mesh(p, nm);
        }

        private static Mesh buildRoundedPrismMesh(float hw, float hh, float hd, float r,
                int cornerSegs) {
            float[][] pts = roundedRectContour(hw, hh, r, cornerSegs);
            int n = pts.length;
            float[] p = new float[4 * n * 9];
            float[] nm = new float[4 * n * 9];
            int o = 0;

            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                float x0 = pts[i][0], y0 = pts[i][1];
                float x1 = pts[j][0], y1 = pts[j][1];

                p[o]=0;  p[o+1]=0;  p[o+2]=hd;   p[o+3]=x0; p[o+4]=y0; p[o+5]=hd;  p[o+6]=x1; p[o+7]=y1; p[o+8]=hd;
                nm[o+2]=1; nm[o+5]=1; nm[o+8]=1;
                o += 9;

                p[o]=0;  p[o+1]=0;  p[o+2]=-hd;  p[o+3]=x1; p[o+4]=y1; p[o+5]=-hd; p[o+6]=x0; p[o+7]=y0; p[o+8]=-hd;
                nm[o+2]=-1; nm[o+5]=-1; nm[o+8]=-1;
                o += 9;

                float ex = x1 - x0, ey = y1 - y0;
                float len = (float) Math.hypot(ex, ey);
                float nx = len > 1e-5f ? (ey / len) : 0f;
                float ny = len > 1e-5f ? (-ex / len) : 1f;

                p[o]=x0; p[o+1]=y0; p[o+2]=hd;   p[o+3]=x0; p[o+4]=y0; p[o+5]=-hd; p[o+6]=x1; p[o+7]=y1; p[o+8]=-hd;
                nm[o]=nx; nm[o+1]=ny; nm[o+3]=nx; nm[o+4]=ny; nm[o+6]=nx; nm[o+7]=ny;
                o += 9;

                p[o]=x0; p[o+1]=y0; p[o+2]=hd;   p[o+3]=x1; p[o+4]=y1; p[o+5]=-hd; p[o+6]=x1; p[o+7]=y1; p[o+8]=hd;
                nm[o]=nx; nm[o+1]=ny; nm[o+3]=nx; nm[o+4]=ny; nm[o+6]=nx; nm[o+7]=ny;
                o += 9;
            }
            return new Mesh(p, nm);
        }

        private static Mesh buildRoundedPlateMesh(float hw, float hh, float r, int cornerSegs,
                float nz) {
            float[][] pts = roundedRectContour(hw, hh, r, cornerSegs);
            int n = pts.length;
            float[] p = new float[n * 9];
            float[] nm = new float[n * 9];
            int o = 0;
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                p[o]=0; p[o+1]=0; p[o+2]=0;
                if (nz > 0) {
                    p[o+3]=pts[i][0]; p[o+4]=pts[i][1]; p[o+5]=0;
                    p[o+6]=pts[j][0]; p[o+7]=pts[j][1]; p[o+8]=0;
                } else {
                    p[o+3]=pts[j][0]; p[o+4]=pts[j][1]; p[o+5]=0;
                    p[o+6]=pts[i][0]; p[o+7]=pts[i][1]; p[o+8]=0;
                }
                nm[o+2]=nz; nm[o+5]=nz; nm[o+8]=nz;
                o += 9;
            }
            return new Mesh(p, nm);
        }

        private static Mesh buildQuadMesh(float x0, float y0, float x1, float y1,
                float x2, float y2, float x3, float y3) {
            float[] p = {
                x0,y0,0, x1,y1,0, x2,y2,0,
                x0,y0,0, x2,y2,0, x3,y3,0,
            };
            float[] n = {
                0,0,1, 0,0,1, 0,0,1,
                0,0,1, 0,0,1, 0,0,1,
            };
            return new Mesh(p, n);
        }

        private static Mesh buildCylinderMesh(int segs) {
            float[] p = new float[segs * 4 * 9];
            float[] nm = new float[segs * 4 * 9];
            int o = 0;
            for (int i = 0; i < segs; i++) {
                double a0 = 2.0 * Math.PI * i / segs;
                double a1 = 2.0 * Math.PI * (i + 1) / segs;
                float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
                float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
                p[o]=0; p[o+1]=1; p[o+2]=0; p[o+3]=c0; p[o+4]=1; p[o+5]=s0; p[o+6]=c1; p[o+7]=1; p[o+8]=s1;
                nm[o+1]=1; nm[o+4]=1; nm[o+7]=1;
                o += 9;
                p[o]=0; p[o+1]=-1; p[o+2]=0; p[o+3]=c1; p[o+4]=-1; p[o+5]=s1; p[o+6]=c0; p[o+7]=-1; p[o+8]=s0;
                nm[o+1]=-1; nm[o+4]=-1; nm[o+7]=-1;
                o += 9;
                p[o]=c0; p[o+1]=1; p[o+2]=s0; p[o+3]=c0; p[o+4]=-1; p[o+5]=s0; p[o+6]=c1; p[o+7]=-1; p[o+8]=s1;
                nm[o]=c0; nm[o+2]=s0; nm[o+3]=c0; nm[o+5]=s0; nm[o+6]=c1; nm[o+8]=s1;
                o += 9;
                p[o]=c0; p[o+1]=1; p[o+2]=s0; p[o+3]=c1; p[o+4]=-1; p[o+5]=s1; p[o+6]=c1; p[o+7]=1; p[o+8]=s1;
                nm[o]=c0; nm[o+2]=s0; nm[o+3]=c1; nm[o+5]=s1; nm[o+6]=c1; nm[o+8]=s1;
                o += 9;
            }
            return new Mesh(p, nm);
        }

        private static Mesh buildBoxMesh() {
            float[] p = {
                -1,-1, 1,  1,-1, 1,  1, 1, 1,  -1,-1, 1,  1, 1, 1, -1, 1, 1,
                 1,-1,-1, -1,-1,-1, -1, 1,-1,   1,-1,-1, -1, 1,-1,  1, 1,-1,
                -1,-1,-1, -1,-1, 1, -1, 1, 1,  -1,-1,-1, -1, 1, 1, -1, 1,-1,
                 1,-1, 1,  1,-1,-1,  1, 1,-1,   1,-1, 1,  1, 1,-1,  1, 1, 1,
                -1, 1, 1,  1, 1, 1,  1, 1,-1,  -1, 1, 1,  1, 1,-1, -1, 1,-1,
                -1,-1,-1,  1,-1,-1,  1,-1, 1,  -1,-1,-1,  1,-1, 1, -1,-1, 1,
            };
            float[] n = {
                 0,0,1, 0,0,1, 0,0,1, 0,0,1, 0,0,1, 0,0,1,
                 0,0,-1, 0,0,-1, 0,0,-1, 0,0,-1, 0,0,-1, 0,0,-1,
                -1,0,0, -1,0,0, -1,0,0, -1,0,0, -1,0,0, -1,0,0,
                 1,0,0, 1,0,0, 1,0,0, 1,0,0, 1,0,0, 1,0,0,
                 0,1,0, 0,1,0, 0,1,0, 0,1,0, 0,1,0, 0,1,0,
                 0,-1,0, 0,-1,0, 0,-1,0, 0,-1,0, 0,-1,0, 0,-1,0,
            };
            return new Mesh(p, n);
        }

        private static Mesh buildDiscMesh(int segs) {
            float[] p = new float[segs * 9];
            float[] n = new float[segs * 9];
            for (int i = 0; i < segs; i++) {
                double a0 = 2.0 * Math.PI * i / segs;
                double a1 = 2.0 * Math.PI * (i + 1) / segs;
                int o = i * 9;
                p[o] = 0; p[o+1] = 0; p[o+2] = 0;
                p[o+3] = (float) Math.cos(a0); p[o+4] = (float) Math.sin(a0); p[o+5] = 0;
                p[o+6] = (float) Math.cos(a1); p[o+7] = (float) Math.sin(a1); p[o+8] = 0;
                n[o+2] = 1; n[o+5] = 1; n[o+8] = 1;
            }
            return new Mesh(p, n);
        }

        private static Mesh buildArcMesh(float rIn, float rOut, float startDeg, float sweepDeg,
                int segs) {
            float[] p = new float[segs * 18];
            float[] n = new float[segs * 18];
            for (int i = 0; i < segs; i++) {
                double a0 = Math.toRadians(startDeg + sweepDeg * i / segs);
                double a1 = Math.toRadians(startDeg + sweepDeg * (i + 1) / segs);
                float c0 = (float) Math.cos(a0), s0 = (float) Math.sin(a0);
                float c1 = (float) Math.cos(a1), s1 = (float) Math.sin(a1);
                int o = i * 18;
                p[o]    = c0 * rIn;  p[o+1]  = s0 * rIn;  p[o+2]  = 0;
                p[o+3]  = c0 * rOut; p[o+4]  = s0 * rOut; p[o+5]  = 0;
                p[o+6]  = c1 * rOut; p[o+7]  = s1 * rOut; p[o+8]  = 0;
                p[o+9]  = c0 * rIn;  p[o+10] = s0 * rIn;  p[o+11] = 0;
                p[o+12] = c1 * rOut; p[o+13] = s1 * rOut; p[o+14] = 0;
                p[o+15] = c1 * rIn;  p[o+16] = s1 * rIn;  p[o+17] = 0;
                for (int k = 2; k < 18; k += 3) n[o + k] = 1f;
            }
            return new Mesh(p, n);
        }

        private static Mesh buildFanBladeMesh() {
            float[] p = {
                0.24f, -0.05f, 0f,   0.98f,  0.05f, 0f,   0.90f,  0.27f, 0f,
                0.24f, -0.05f, 0f,   0.90f,  0.27f, 0f,   0.22f,  0.11f, 0f,
            };
            float[] n = {
                0, 0.2f, 0.98f,  0, 0.2f, 0.98f,  0, 0.2f, 0.98f,
                0, 0.2f, 0.98f,  0, 0.2f, 0.98f,  0, 0.2f, 0.98f,
            };
            return new Mesh(p, n);
        }

        private static Mesh buildRedMagicXMesh() {
            List<Float> pos = new ArrayList<>();
            addPolyQuad(pos, -0.78f,  0.96f, -0.46f,  0.96f,  0.76f, -0.96f,  0.44f, -0.96f);
            addPolyQuad(pos,  0.52f,  0.96f,  0.84f,  0.96f,  0.04f, -0.08f, -0.22f,  0.04f);
            addPolyQuad(pos, -0.14f, -0.06f,  0.10f, -0.16f, -0.52f, -0.92f, -0.80f, -0.78f);
            addPolyQuad(pos, -0.78f, -0.30f, -0.56f, -0.18f, -0.56f, -0.78f, -0.78f, -0.82f);
            return buildFlatZMesh(pos);
        }

        private static Mesh buildRedMagicCrestMesh() {
            List<Float> pos = new ArrayList<>();
            addPolyQuad(pos, -0.10f,  0.86f,  0.10f,  0.86f,  0.06f, -0.98f, -0.06f, -0.98f);
            addPolyQuad(pos, -0.44f,  0.92f, -0.24f,  0.74f, -0.18f, -0.56f, -0.36f, -0.36f);
            addPolyQuad(pos,  0.24f,  0.74f,  0.44f,  0.92f,  0.36f, -0.36f,  0.18f, -0.56f);
            addPolyQuad(pos, -0.76f,  0.54f, -0.56f,  0.34f, -0.48f, -0.46f, -0.66f, -0.18f);
            addPolyQuad(pos,  0.56f,  0.34f,  0.76f,  0.54f,  0.66f, -0.18f,  0.48f, -0.46f);
            addPolyQuad(pos, -0.38f,  0.08f,  0.38f,  0.08f,  0.30f, -0.10f, -0.30f, -0.10f);
            return buildFlatZMesh(pos);
        }

        private static void addPolyQuad(List<Float> out,
                float x0, float y0, float x1, float y1,
                float x2, float y2, float x3, float y3) {
            out.add(x0); out.add(y0); out.add(0f);
            out.add(x1); out.add(y1); out.add(0f);
            out.add(x2); out.add(y2); out.add(0f);
            out.add(x0); out.add(y0); out.add(0f);
            out.add(x2); out.add(y2); out.add(0f);
            out.add(x3); out.add(y3); out.add(0f);
        }

        private static Mesh buildFlatZMesh(List<Float> posList) {
            float[] p = new float[posList.size()];
            float[] n = new float[posList.size()];
            for (int i = 0; i < p.length; i++) {
                p[i] = posList.get(i);
                n[i] = (i % 3 == 2) ? 1f : 0f;
            }
            return new Mesh(p, n);
        }
    }
}
