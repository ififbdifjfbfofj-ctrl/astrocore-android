#include <jni.h>

#include <climits>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <exception>
#include <new>
#include <utility>
#include <vector>

#include "processing/analysis.h"
#include "processing/preprocessing.h"
#include "processing/rendering.h"
#include "processing/resampling.h"
#include "processing/stacking.h"

namespace {

void throwIllegalArgument(JNIEnv* env, const char* message) {
    jclass exceptionClass = env->FindClass("java/lang/IllegalArgumentException");
    if (exceptionClass != nullptr) {
        env->ThrowNew(exceptionClass, message);
    }
}

void throwOutOfMemory(JNIEnv* env) {
    jclass exceptionClass = env->FindClass("java/lang/OutOfMemoryError");
    if (exceptionClass != nullptr) {
        env->ThrowNew(exceptionClass, "Native processing buffer allocation failed");
    }
}

bool checkedProduct(std::size_t left, std::size_t right, std::size_t* result) {
    if (left != 0 && right > static_cast<std::size_t>(INT_MAX) / left) {
        return false;
    }
    *result = left * right;
    return *result <= static_cast<std::size_t>(INT_MAX);
}

bool checkedRgbSize(JNIEnv* env, int width, int height, std::size_t* pixels, std::size_t* values) {
    if (width <= 0 || height <= 0 ||
        !checkedProduct(static_cast<std::size_t>(width), static_cast<std::size_t>(height), pixels) ||
        !checkedProduct(*pixels, 3, values)) {
        throwIllegalArgument(env, "Image dimensions are too large");
        return false;
    }
    return true;
}

bool readFloatArray(JNIEnv* env, jfloatArray array, std::size_t expected, std::vector<float>* values) {
    if (array == nullptr) {
        throwIllegalArgument(env, "Input array is null");
        return false;
    }
    const jsize length = env->GetArrayLength(array);
    if (length < 0 || static_cast<std::size_t>(length) != expected) {
        throwIllegalArgument(env, "Input array length does not match dimensions");
        return false;
    }
    try {
        values->resize(expected);
    } catch (const std::bad_alloc&) {
        throwOutOfMemory(env);
        return false;
    }
    if (expected > 0) {
        env->GetFloatArrayRegion(array, 0, static_cast<jsize>(expected), values->data());
        if (env->ExceptionCheck()) {
            return false;
        }
    }
    return true;
}

bool readShortArray(JNIEnv* env, jshortArray array, std::size_t expected, std::vector<std::uint16_t>* values) {
    if (array == nullptr) {
        throwIllegalArgument(env, "Raw array is null");
        return false;
    }
    const jsize length = env->GetArrayLength(array);
    if (length < 0 || static_cast<std::size_t>(length) != expected) {
        throwIllegalArgument(env, "Raw array length does not match dimensions");
        return false;
    }
    std::vector<jshort> signedValues;
    try {
        signedValues.resize(expected);
        values->resize(expected);
    } catch (const std::bad_alloc&) {
        throwOutOfMemory(env);
        return false;
    }
    if (expected > 0) {
        env->GetShortArrayRegion(array, 0, static_cast<jsize>(expected), signedValues.data());
        if (env->ExceptionCheck()) {
            return false;
        }
        for (std::size_t index = 0; index < expected; ++index) {
            (*values)[index] = static_cast<std::uint16_t>(signedValues[index]);
        }
    }
    return true;
}

bool readIntArray(JNIEnv* env, jintArray array, std::size_t expected, std::vector<int>* values) {
    if (array == nullptr) {
        throwIllegalArgument(env, "Pattern array is null");
        return false;
    }
    const jsize length = env->GetArrayLength(array);
    if (length < 0 || static_cast<std::size_t>(length) != expected) {
        throwIllegalArgument(env, "Pattern array length does not match dimensions");
        return false;
    }
    try {
        values->resize(expected);
    } catch (const std::bad_alloc&) {
        throwOutOfMemory(env);
        return false;
    }
    if (expected > 0) {
        env->GetIntArrayRegion(array, 0, static_cast<jsize>(expected), values->data());
        if (env->ExceptionCheck()) {
            return false;
        }
    }
    return true;
}

jfloatArray toFloatArray(JNIEnv* env, const std::vector<float>& values) {
    if (values.size() > static_cast<std::size_t>(INT_MAX)) {
        throwIllegalArgument(env, "Output array is too large");
        return nullptr;
    }
    jfloatArray result = env->NewFloatArray(static_cast<jsize>(values.size()));
    if (result == nullptr) {
        return nullptr;
    }
    if (!values.empty()) {
        env->SetFloatArrayRegion(result, 0, static_cast<jsize>(values.size()), values.data());
    }
    return result;
}

jfloatArray starsToFloatArray(JNIEnv* env, const std::vector<astrocore::Star>& stars) {
    if (stars.size() > static_cast<std::size_t>(INT_MAX / 3)) {
        throwIllegalArgument(env, "Too many stars");
        return nullptr;
    }
    std::vector<float> values;
    try {
        values.reserve(stars.size() * 3);
    } catch (const std::bad_alloc&) {
        throwOutOfMemory(env);
        return nullptr;
    }
    for (const auto& star : stars) {
        values.push_back(star.x);
        values.push_back(star.y);
        values.push_back(star.signalToNoise);
    }
    return toFloatArray(env, values);
}

bool readStars(JNIEnv* env, jfloatArray array, std::vector<astrocore::Star>* stars) {
    if (array == nullptr || env->GetArrayLength(array) % 3 != 0) {
        throwIllegalArgument(env, "Star arrays must contain x, y, SNR triplets");
        return false;
    }
    const std::size_t count = static_cast<std::size_t>(env->GetArrayLength(array) / 3);
    std::vector<float> values;
    if (!readFloatArray(env, array, count * 3, &values)) {
        return false;
    }
    try {
        stars->reserve(count);
    } catch (const std::bad_alloc&) {
        throwOutOfMemory(env);
        return false;
    }
    for (std::size_t index = 0; index < count; ++index) {
        stars->push_back(astrocore::Star{values[index * 3], values[index * 3 + 1], values[index * 3 + 2]});
    }
    return true;
}

}  // namespace

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_astrocore_processing_NativeBridge_stackTile(
    JNIEnv* env,
    jclass /* clazz */,
    jfloatArray input,
    jint frameCount,
    jint width,
    jint height,
    jint mode,
    jfloat sigma) {
    if (frameCount <= 0 || mode < 0 || mode > 2 ||
        !std::isfinite(static_cast<float>(sigma)) || sigma <= 0.0f) {
        throwIllegalArgument(env, "Invalid stacking arguments");
        return nullptr;
    }
    std::size_t pixels = 0;
    std::size_t frameValues = 0;
    std::size_t inputSize = 0;
    if (!checkedRgbSize(env, width, height, &pixels, &frameValues) ||
        !checkedProduct(frameValues, static_cast<std::size_t>(frameCount), &inputSize)) {
        return nullptr;
    }
    try {
        std::vector<float> inputValues;
        if (!readFloatArray(env, input, inputSize, &inputValues)) {
            return nullptr;
        }
        const auto modeValue = static_cast<astrocore::StackMode>(mode);
        std::vector<float> output = astrocore::stackTile(
            inputValues.data(), static_cast<std::size_t>(frameCount), width, height,
            modeValue, static_cast<float>(sigma));
        return toFloatArray(env, output);
    } catch (const std::bad_alloc&) {
        throwOutOfMemory(env);
    } catch (const std::exception& error) {
        throwIllegalArgument(env, error.what());
    }
    return nullptr;
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_astrocore_processing_NativeBridge_renderTile(
    JNIEnv* env,
    jclass /* clazz */,
    jfloatArray input,
    jint width,
    jint height,
    jfloat blackPoint,
    jfloat whitePoint,
    jfloat exposure,
    jfloat whiteBalanceR,
    jfloat whiteBalanceG,
    jfloat whiteBalanceB,
    jfloat gamma) {
    std::size_t pixels = 0;
    std::size_t inputSize = 0;
    if (!checkedRgbSize(env, width, height, &pixels, &inputSize)) {
        return nullptr;
    }
    try {
        std::vector<float> inputValues;
        if (!readFloatArray(env, input, inputSize, &inputValues)) {
            return nullptr;
        }
        astrocore::RenderSettings settings{
            static_cast<float>(blackPoint), static_cast<float>(whitePoint),
            static_cast<float>(exposure), static_cast<float>(whiteBalanceR),
            static_cast<float>(whiteBalanceG), static_cast<float>(whiteBalanceB),
            static_cast<float>(gamma)
        };
        const std::vector<std::uint32_t> rendered = astrocore::renderTile(
            inputValues.data(), width, height, settings);
        if (rendered.size() > static_cast<std::size_t>(INT_MAX)) {
            throwIllegalArgument(env, "Output array is too large");
            return nullptr;
        }
        jintArray result = env->NewIntArray(static_cast<jsize>(rendered.size()));
        if (result == nullptr) {
            return nullptr;
        }
        std::vector<jint> output;
        output.reserve(rendered.size());
        for (std::uint32_t value : rendered) {
            output.push_back(static_cast<jint>(value));
        }
        if (!output.empty()) {
            env->SetIntArrayRegion(result, 0, static_cast<jsize>(output.size()), output.data());
        }
        return result;
    } catch (const std::bad_alloc&) {
        throwOutOfMemory(env);
    } catch (const std::exception& error) {
        throwIllegalArgument(env, error.what());
    }
    return nullptr;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_astrocore_processing_NativeBridge_preprocessTile(
    JNIEnv* env,
    jclass /* clazz */,
    jshortArray raw,
    jint width,
    jint height,
    jint originX,
    jint originY,
    jint patternWidth,
    jint patternHeight,
    jintArray pattern,
    jfloat blackLevel,
    jfloat whiteLevel,
    jfloat whiteBalanceR,
    jfloat whiteBalanceG,
    jfloat whiteBalanceB) {
    std::size_t rawSize = 0;
    std::size_t patternSize = 0;
    if (width <= 0 || height <= 0 || patternWidth <= 0 || patternHeight <= 0 ||
        !checkedProduct(static_cast<std::size_t>(width), static_cast<std::size_t>(height), &rawSize) ||
        !checkedProduct(static_cast<std::size_t>(patternWidth), static_cast<std::size_t>(patternHeight), &patternSize)) {
        throwIllegalArgument(env, "Invalid preprocessing dimensions");
        return nullptr;
    }
    try {
        std::vector<std::uint16_t> rawValues;
        std::vector<int> patternValues;
        if (!readShortArray(env, raw, rawSize, &rawValues) ||
            !readIntArray(env, pattern, patternSize, &patternValues)) {
            return nullptr;
        }
        astrocore::CfaPattern cfa{patternWidth, patternHeight, std::move(patternValues)};
        astrocore::RawCalibration calibration{
            static_cast<float>(blackLevel), static_cast<float>(whiteLevel),
            static_cast<float>(whiteBalanceR), static_cast<float>(whiteBalanceG),
            static_cast<float>(whiteBalanceB)
        };
        return toFloatArray(env, astrocore::preprocessTile(
            rawValues.data(), width, height, originX, originY, cfa, calibration));
    } catch (const std::bad_alloc&) {
        throwOutOfMemory(env);
    } catch (const std::exception& error) {
        throwIllegalArgument(env, error.what());
    }
    return nullptr;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_astrocore_processing_NativeBridge_preprocessTileWithBlackPattern(
    JNIEnv* env,
    jclass /* clazz */,
    jshortArray raw,
    jint width,
    jint height,
    jint originX,
    jint originY,
    jint patternWidth,
    jint patternHeight,
    jintArray pattern,
    jfloat blackLevel,
    jfloat whiteLevel,
    jfloat whiteBalanceR,
    jfloat whiteBalanceG,
    jfloat whiteBalanceB,
    jint blackPatternWidth,
    jint blackPatternHeight,
    jfloatArray blackLevels) {
    std::size_t rawSize = 0;
    std::size_t patternSize = 0;
    std::size_t blackPatternSize = 0;
    if (width <= 0 || height <= 0 || patternWidth <= 0 || patternHeight <= 0 ||
        blackPatternWidth <= 0 || blackPatternHeight <= 0 ||
        !checkedProduct(static_cast<std::size_t>(width), static_cast<std::size_t>(height), &rawSize) ||
        !checkedProduct(static_cast<std::size_t>(patternWidth), static_cast<std::size_t>(patternHeight), &patternSize) ||
        !checkedProduct(static_cast<std::size_t>(blackPatternWidth), static_cast<std::size_t>(blackPatternHeight), &blackPatternSize)) {
        throwIllegalArgument(env, "Invalid preprocessing dimensions");
        return nullptr;
    }
    try {
        std::vector<std::uint16_t> rawValues;
        std::vector<int> patternValues;
        std::vector<float> blackValues;
        if (!readShortArray(env, raw, rawSize, &rawValues) ||
            !readIntArray(env, pattern, patternSize, &patternValues) ||
            !readFloatArray(env, blackLevels, blackPatternSize, &blackValues)) {
            return nullptr;
        }
        astrocore::CfaPattern cfa{patternWidth, patternHeight, std::move(patternValues)};
        astrocore::RawCalibration calibration{
            static_cast<float>(blackLevel), static_cast<float>(whiteLevel),
            static_cast<float>(whiteBalanceR), static_cast<float>(whiteBalanceG),
            static_cast<float>(whiteBalanceB)
        };
        calibration.blackPatternWidth = blackPatternWidth;
        calibration.blackPatternHeight = blackPatternHeight;
        calibration.blackLevels = std::move(blackValues);
        return toFloatArray(env, astrocore::preprocessTileWithBlackPattern(
            rawValues.data(), width, height, originX, originY, cfa, calibration,
            blackPatternWidth, blackPatternHeight, calibration.blackLevels));
    } catch (const std::bad_alloc&) {
        throwOutOfMemory(env);
    } catch (const std::exception& error) {
        throwIllegalArgument(env, error.what());
    }
    return nullptr;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_astrocore_processing_NativeBridge_detectStars(
    JNIEnv* env,
    jclass /* clazz */,
    jfloatArray input,
    jint width,
    jint height,
    jfloat thresholdSigma,
    jint minRadius,
    jint maxRadius,
    jint maxStars) {
    std::size_t pixels = 0;
    if (width <= 0 || height <= 0 ||
        !checkedProduct(static_cast<std::size_t>(width), static_cast<std::size_t>(height), &pixels)) {
        throwIllegalArgument(env, "Invalid star detection dimensions");
        return nullptr;
    }
    try {
        std::vector<float> inputValues;
        if (!readFloatArray(env, input, pixels, &inputValues)) {
            return nullptr;
        }
        return starsToFloatArray(env, astrocore::detectStars(
            inputValues.data(), width, height, static_cast<float>(thresholdSigma),
            minRadius, maxRadius, maxStars));
    } catch (const std::bad_alloc&) {
        throwOutOfMemory(env);
    } catch (const std::exception& error) {
        throwIllegalArgument(env, error.what());
    }
    return nullptr;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_astrocore_processing_NativeBridge_estimateTransform(
    JNIEnv* env,
    jclass /* clazz */,
    jfloatArray reference,
    jfloatArray moving,
    jfloat maxRotationDegrees,
    jfloat maxTranslationPixels,
    jfloat tolerancePixels) {
    try {
        std::vector<astrocore::Star> referenceStars;
        std::vector<astrocore::Star> movingStars;
        if (!readStars(env, reference, &referenceStars) ||
            !readStars(env, moving, &movingStars)) {
            return nullptr;
        }
        const auto result = astrocore::estimateTransform(
            referenceStars, movingStars, static_cast<float>(maxRotationDegrees),
            static_cast<float>(maxTranslationPixels), static_cast<float>(tolerancePixels));
        const std::vector<float> output{
            result.transform.translationX, result.transform.translationY,
            result.transform.rotationRadians, result.residualPixels,
            static_cast<float>(result.inlierCount)
        };
        return toFloatArray(env, output);
    } catch (const std::bad_alloc&) {
        throwOutOfMemory(env);
    } catch (const std::exception& error) {
        throwIllegalArgument(env, error.what());
    }
    return nullptr;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_astrocore_processing_NativeBridge_resampleTile(
    JNIEnv* env,
    jclass /* clazz */,
    jfloatArray input,
    jint inputWidth,
    jint inputHeight,
    jint inputOriginX,
    jint inputOriginY,
    jint outputWidth,
    jint outputHeight,
    jint outputOriginX,
    jint outputOriginY,
    jfloat translationX,
    jfloat translationY,
    jfloat rotationRadians) {
    std::size_t inputPixels = 0;
    std::size_t inputSize = 0;
    std::size_t outputPixels = 0;
    std::size_t outputSize = 0;
    if (!checkedRgbSize(env, inputWidth, inputHeight, &inputPixels, &inputSize) ||
        !checkedRgbSize(env, outputWidth, outputHeight, &outputPixels, &outputSize)) {
        return nullptr;
    }
    try {
        std::vector<float> inputValues;
        if (!readFloatArray(env, input, inputSize, &inputValues)) {
            return nullptr;
        }
        const astrocore::FrameTransform transform{
            static_cast<float>(translationX), static_cast<float>(translationY),
            static_cast<float>(rotationRadians)
        };
        return toFloatArray(env, astrocore::resampleTile(
            inputValues.data(), inputWidth, inputHeight, inputOriginX, inputOriginY,
            outputWidth, outputHeight, outputOriginX, outputOriginY, transform));
    } catch (const std::bad_alloc&) {
        throwOutOfMemory(env);
    } catch (const std::exception& error) {
        throwIllegalArgument(env, error.what());
    }
    return nullptr;
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_astrocore_processing_NativeBridge_conservativeDenoise(
    JNIEnv* env,
    jclass /* clazz */,
    jfloatArray input,
    jint width,
    jint height,
    jfloat strength,
    jfloat edgeThreshold) {
    std::size_t pixels = 0;
    std::size_t inputSize = 0;
    if (!checkedRgbSize(env, width, height, &pixels, &inputSize)) {
        return nullptr;
    }
    try {
        std::vector<float> inputValues;
        if (!readFloatArray(env, input, inputSize, &inputValues)) {
            return nullptr;
        }
        return toFloatArray(env, astrocore::conservativeDenoise(
            inputValues.data(), width, height, static_cast<float>(strength),
            static_cast<float>(edgeThreshold)));
    } catch (const std::bad_alloc&) {
        throwOutOfMemory(env);
    } catch (const std::exception& error) {
        throwIllegalArgument(env, error.what());
    }
    return nullptr;
}
