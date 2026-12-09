#pragma once

#include <oboe/Oboe.h>
#include <atomic>
#include <array>
#include <cmath>
#include <cstdint>

struct IQBasebandSample
{
    float iVal;
    float qVal;
    float carrierGoertzelMag;
    float noiseGoertzelMag;
};

struct SonarMetrics
{
    float motionIntensity;
    float breathingRateBpm;
    float confidence;
    float gestureImpulse;
    float carrierSnrDb;
    float latestBreathWave;
};

class BiquadFilter
{
public:
    void configureLowPass(double sampleRate, double cutoffHz);
    void configureHighPass(double sampleRate, double cutoffHz);
    void reset();
    double process(double input);

private:
    double b0 = 1.0, b1 = 0.0, b2 = 0.0;
    double a1 = 0.0, a2 = 0.0;
    double z1 = 0.0, z2 = 0.0;
};

class SonarEngine
{
public:
    SonarEngine() = default;
    ~SonarEngine();

    bool start(double carrierFreqHz = 18750.0);
    void stop();
    SonarMetrics pollAndProcessMetrics();

private:
    class OutputCallback : public oboe::AudioStreamDataCallback
    {
    public:
        explicit OutputCallback(SonarEngine *parent) : engine(parent) {}
        oboe::DataCallbackResult onAudioReady(
            oboe::AudioStream *stream, void *audioData, int32_t numFrames) override;

    private:
        SonarEngine *engine;
    };

    class InputCallback : public oboe::AudioStreamDataCallback
    {
    public:
        explicit InputCallback(SonarEngine *parent) : engine(parent) {}
        oboe::DataCallbackResult onAudioReady(
            oboe::AudioStream *stream, void *audioData, int32_t numFrames) override;

    private:
        SonarEngine *engine;
    };

    class StreamErrorCallback : public oboe::AudioStreamErrorCallback
    {
    public:
        StreamErrorCallback(SonarEngine *parent, const char *label)
            : engine(parent), streamLabel(label) {}
        void onErrorBeforeClose(oboe::AudioStream *oboeStream, oboe::Result error) override;
        void onErrorAfterClose(oboe::AudioStream *oboeStream, oboe::Result error) override;

    private:
        SonarEngine *engine;
        const char *streamLabel;
    };

    static constexpr int32_t kSampleRate = 48000;
    static constexpr int32_t kDecimationFactor = 480;
    static constexpr double kBasebandRate = 100.0;
    static constexpr size_t kRingCapacity = 2048;
    static constexpr size_t kBreathWindowSize = 2000;

    std::shared_ptr<oboe::AudioStream> outputStream;
    std::shared_ptr<oboe::AudioStream> inputStream;
    std::unique_ptr<OutputCallback> outCallback;
    std::unique_ptr<InputCallback> inCallback;
    std::unique_ptr<StreamErrorCallback> outErrorCallback;
    std::unique_ptr<StreamErrorCallback> inErrorCallback;

    std::atomic<bool> isRunning{false};
    std::atomic<bool> streamFailed{false};
    double carrierHz = 18750.0;
    double txPhase = 0.0;
    double rxPhase = 0.0;
    double phaseStep = 0.0;
    int32_t actualOutputRate = kSampleRate;
    int32_t actualInputRate = kSampleRate;
    int32_t decimationFactor = kDecimationFactor;
    double txPhaseStep = 0.0;
    double rxPhaseStep = 0.0;

    double decAccumI = 0.0;
    double decAccumQ = 0.0;
    int32_t decCounter = 0;

    double gCoeffCarrier = 0.0;
    double gCoeffNoise = 0.0;
    double gCarrierS1 = 0.0, gCarrierS2 = 0.0;
    double gNoiseS1 = 0.0, gNoiseS2 = 0.0;
    int32_t gSampleCount = 0;
    float lastCarrierMag = 0.0f;
    float lastNoiseMag = 1e-6f;

    std::array<IQBasebandSample, kRingCapacity> ringBuffer{};
    std::atomic<size_t> ringWriteIdx{0};
    std::atomic<size_t> ringReadIdx{0};

    double staticI = 0.0;
    double staticQ = 0.0;
    bool staticInitialized = false;
    double prevAngle = 0.0;
    double unwrappedPhase = 0.0;
    double prevUnwrappedPhase = 0.0;
    bool phaseInitialized = false;

    BiquadFilter breathHighPass;
    BiquadFilter breathLowPass;

    std::array<float, kBreathWindowSize> breathHistory{};
    size_t breathHistoryIdx = 0;
    size_t breathHistoryCount = 0;

    bool pushRingSample(const IQBasebandSample &sample);
    bool popRingSample(IQBasebandSample &out);
    float estimateBreathingBpm() const;
};