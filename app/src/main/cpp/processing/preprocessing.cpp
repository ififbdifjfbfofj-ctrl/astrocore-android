#include "processing/preprocessing.h"

#include <algorithm>
#include <cmath>
#include <limits>
#include <stdexcept>

namespace astrocore {
namespace {

float normalizedSample(
    std::uint16_t sample,
    const RawCalibration& calibration,
    int sensorX,
    int sensorY) {
    float blackLevel = calibration.blackLevel;
    if (!calibration.blackLevels.empty()) {
        const std::size_t patternWidth = static_cast<std::size_t>(calibration.blackPatternWidth);
        const std::size_t patternHeight = static_cast<std::size_t>(calibration.blackPatternHeight);
        if (calibration.blackPatternWidth <= 0 || calibration.blackPatternHeight <= 0 ||
            patternWidth > std::numeric_limits<std::size_t>::max() / patternHeight ||
            calibration.blackLevels.size() != patternWidth * patternHeight) {
            throw std::invalid_argument("Invalid DNG black-level pattern");
        }
        if (calibration.blackLevels.size() == 1) {
            blackLevel = calibration.blackLevels[0];
        } else if (calibration.blackLevels.size() > 1) {
            const int patternX = ((sensorX % calibration.blackPatternWidth) +
                calibration.blackPatternWidth) % calibration.blackPatternWidth;
            const int patternY = ((sensorY % calibration.blackPatternHeight) +
                calibration.blackPatternHeight) % calibration.blackPatternHeight;
            blackLevel = calibration.blackLevels[
                patternY * calibration.blackPatternWidth + patternX];
        }
    }
    const float range = calibration.whiteLevel - blackLevel;
    if (!(range > 0.0f) || !std::isfinite(range) || !std::isfinite(blackLevel)) {
        throw std::invalid_argument("DNG white level must exceed black level");
    }
    const float value = (static_cast<float>(sample) - blackLevel) / range;
    // Negative values are below the black point; retain positive highlights so
    // the renderer, rather than the raw preprocessing stage, performs clipping.
    return std::max(0.0f, value);
}

int colorAt(const CfaPattern& pattern, int x, int y) {
    const int patternX = ((x % pattern.width) + pattern.width) % pattern.width;
    const int patternY = ((y % pattern.height) + pattern.height) % pattern.height;
    return pattern.colors[patternY * pattern.width + patternX];
}

float channelGain(int channel, const RawCalibration& calibration) {
    switch (channel) {
        case 0: return calibration.whiteBalanceR;
        case 1: return calibration.whiteBalanceG;
        default: return calibration.whiteBalanceB;
    }
}

}  // namespace

std::vector<float> preprocessTile(
    const std::uint16_t* raw,
    int width,
    int height,
    int originX,
    int originY,
    const CfaPattern& pattern,
    const RawCalibration& calibration) {
    if (raw == nullptr || width <= 0 || height <= 0) {
        throw std::invalid_argument("Invalid CFA tile");
    }
    const std::size_t patternPixels = pattern.width > 0 && pattern.height > 0
        ? static_cast<std::size_t>(pattern.width) * static_cast<std::size_t>(pattern.height)
        : 0;
    if (pattern.width <= 0 || pattern.height <= 0 ||
        patternPixels / static_cast<std::size_t>(pattern.width) !=
            static_cast<std::size_t>(pattern.height) ||
        pattern.colors.size() != patternPixels) {
        throw std::invalid_argument("Invalid CFA pattern");
    }
    for (int color : pattern.colors) {
        if (color < 0 || color > 2) {
            throw std::invalid_argument("CFA colors must be red, green, or blue");
        }
    }
    if (!std::isfinite(calibration.blackLevel) || !std::isfinite(calibration.whiteLevel) ||
        !std::isfinite(calibration.whiteBalanceR) || !std::isfinite(calibration.whiteBalanceG) ||
        !std::isfinite(calibration.whiteBalanceB) || calibration.whiteLevel <= calibration.blackLevel ||
        calibration.whiteBalanceR <= 0.0f || calibration.whiteBalanceG <= 0.0f ||
        calibration.whiteBalanceB <= 0.0f) {
        throw std::invalid_argument("Invalid raw calibration");
    }
    if (!calibration.blackLevels.empty()) {
        const std::size_t blackPatternWidth = static_cast<std::size_t>(calibration.blackPatternWidth);
        const std::size_t blackPatternHeight = static_cast<std::size_t>(calibration.blackPatternHeight);
        if (calibration.blackPatternWidth <= 0 || calibration.blackPatternHeight <= 0 ||
            blackPatternWidth > std::numeric_limits<std::size_t>::max() / blackPatternHeight ||
            blackPatternWidth * blackPatternHeight != calibration.blackLevels.size()) {
            throw std::invalid_argument("Invalid DNG black-level pattern");
        }
        for (float level : calibration.blackLevels) {
            if (!std::isfinite(level) || calibration.whiteLevel <= level) {
                throw std::invalid_argument("Invalid DNG black-level value");
            }
        }
    }
    const std::size_t pixelCount = static_cast<std::size_t>(width) *
        static_cast<std::size_t>(height);
    if (pixelCount / static_cast<std::size_t>(width) != static_cast<std::size_t>(height) ||
        pixelCount > std::numeric_limits<std::size_t>::max() / 3) {
        throw std::invalid_argument("CFA tile dimensions overflow");
    }

    std::vector<float> output(pixelCount * 3, std::numeric_limits<float>::quiet_NaN());
    // A radius of two supports Bayer and other common rectangular CFAs while
    // still providing a small, bounded interpolation kernel.
    constexpr int radius = 2;
    for (int y = 0; y < height; ++y) {
        for (int x = 0; x < width; ++x) {
            const int sensorX = originX + x;
            const int sensorY = originY + y;
            for (int channel = 0; channel < 3; ++channel) {
                double weightedSum = 0.0;
                double weightSum = 0.0;
                for (int dy = -radius; dy <= radius; ++dy) {
                    for (int dx = -radius; dx <= radius; ++dx) {
                        const int sampleX = x + dx;
                        const int sampleY = y + dy;
                        if (sampleX < 0 || sampleX >= width || sampleY < 0 || sampleY >= height) {
                            continue;
                        }
                        if (colorAt(pattern, sensorX + dx, sensorY + dy) != channel) {
                            continue;
                        }
                        const float sample = normalizedSample(
                            raw[static_cast<std::size_t>(sampleY) * width + sampleX],
                            calibration,
                            sensorX + dx,
                            sensorY + dy);
                        // Prefer nearby samples and the measured sample itself.
                        const double distance = static_cast<double>(dx * dx + dy * dy);
                        const double weight = 1.0 / (1.0 + distance);
                        weightedSum += static_cast<double>(sample) * weight;
                        weightSum += weight;
                    }
                }
                if (weightSum > 0.0) {
                    output[(static_cast<std::size_t>(y) * width + x) * 3 + channel] =
                        static_cast<float>(weightedSum / weightSum) *
                        channelGain(channel, calibration);
                }
            }
        }
    }
    return output;
}

std::vector<float> preprocessTileWithBlackPattern(
    const std::uint16_t* raw,
    int width,
    int height,
    int originX,
    int originY,
    const CfaPattern& pattern,
    const RawCalibration& calibration,
    int blackPatternWidth,
    int blackPatternHeight,
    const std::vector<float>& blackLevels) {
    RawCalibration calibrated = calibration;
    calibrated.blackPatternWidth = blackPatternWidth;
    calibrated.blackPatternHeight = blackPatternHeight;
    calibrated.blackLevels = blackLevels;
    return preprocessTile(raw, width, height, originX, originY, pattern, calibrated);
}

std::vector<float> conservativeDenoise(
    const float* input,
    int width,
    int height,
    float strength,
    float edgeThreshold) {
    if (input == nullptr || width <= 0 || height <= 0 ||
        !std::isfinite(strength) || !std::isfinite(edgeThreshold) ||
        strength < 0.0f || strength > 1.0f || edgeThreshold <= 0.0f) {
        throw std::invalid_argument("Invalid denoise arguments");
    }
    const std::size_t pixelCount = static_cast<std::size_t>(width) *
        static_cast<std::size_t>(height);
    if (pixelCount / static_cast<std::size_t>(width) != static_cast<std::size_t>(height) ||
        pixelCount > std::numeric_limits<std::size_t>::max() / 3) {
        throw std::invalid_argument("Denoise dimensions overflow");
    }
    std::vector<float> output(pixelCount * 3);
    for (int y = 0; y < height; ++y) {
        for (int x = 0; x < width; ++x) {
            const std::size_t centerIndex =
                (static_cast<std::size_t>(y) * width + x) * 3;
            const float centerLuma = input[centerIndex] * 0.2126f +
                input[centerIndex + 1] * 0.7152f + input[centerIndex + 2] * 0.0722f;
            double sum[3] = {0.0, 0.0, 0.0};
            double weights[3] = {0.0, 0.0, 0.0};
            float largestDifference = 0.0f;
            for (int dy = -1; dy <= 1; ++dy) {
                for (int dx = -1; dx <= 1; ++dx) {
                    const int nx = x + dx;
                    const int ny = y + dy;
                    if (nx < 0 || nx >= width || ny < 0 || ny >= height || (dx == 0 && dy == 0)) {
                        continue;
                    }
                    const std::size_t index =
                        (static_cast<std::size_t>(ny) * width + nx) * 3;
                    const float luma = input[index] * 0.2126f +
                        input[index + 1] * 0.7152f + input[index + 2] * 0.0722f;
                    if (!std::isfinite(luma) || !std::isfinite(centerLuma)) {
                        continue;
                    }
                    const float difference = std::abs(luma - centerLuma);
                    largestDifference = std::max(largestDifference, difference);
                    const float spatial = (dx == 0 && dy == 0) ? 1.0f : 0.7071f;
                    const float colorWeight = std::exp(
                        -static_cast<float>(difference * difference) /
                        (2.0f * edgeThreshold * edgeThreshold));
                    const float weight = spatial * colorWeight;
                    for (int channel = 0; channel < 3; ++channel) {
                        if (std::isfinite(input[index + channel])) {
                            sum[channel] += static_cast<double>(input[index + channel]) * weight;
                            weights[channel] += weight;
                        }
                    }
                }
            }
            for (int channel = 0; channel < 3; ++channel) {
                const float center = input[centerIndex + channel];
                if (!std::isfinite(center)) {
                    output[centerIndex + channel] = center;
                    continue;
                }
                // Do not smooth a star core, a sharp edge, or a clipped peak.
                const bool preserve = largestDifference > edgeThreshold * 2.0f ||
                    center > edgeThreshold * 4.0f;
                const float average = weights[channel] > 0.0
                    ? static_cast<float>(sum[channel] / weights[channel])
                    : center;
                const float blend = preserve ? 0.0f : strength * 0.35f;
                output[centerIndex + channel] = center + (average - center) * blend;
            }
        }
    }
    return output;
}

}  // namespace astrocore
