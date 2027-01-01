#ifndef ASTROCORE_PROCESSING_PREPROCESSING_H
#define ASTROCORE_PROCESSING_PREPROCESSING_H

#include <cstdint>
#include <utility>
#include <vector>

namespace astrocore {

struct CfaPattern {
    int width;
    int height;
    // DNG values: 0 = red, 1 = green, 2 = blue.
    std::vector<int> colors;
};

struct RawCalibration {
    float blackLevel;
    float whiteLevel;
    float whiteBalanceR;
    float whiteBalanceG;
    float whiteBalanceB;
    // Optional DNG BlackLevelRepeatDim/BlackLevel pattern. Empty uses the
    // scalar blackLevel above; a single value is equivalent to scalar calibration.
    int blackPatternWidth = 1;
    int blackPatternHeight = 1;
    std::vector<float> blackLevels;

    RawCalibration(
        float black,
        float white,
        float balanceR,
        float balanceG,
        float balanceB,
        int patternWidth = 1,
        int patternHeight = 1,
        std::vector<float> levels = {})
        : blackLevel(black),
          whiteLevel(white),
          whiteBalanceR(balanceR),
          whiteBalanceG(balanceG),
          whiteBalanceB(balanceB),
          blackPatternWidth(patternWidth),
          blackPatternHeight(patternHeight),
          blackLevels(std::move(levels)) {}
};

// Raw samples are unsigned 16-bit values in a tile. The tile origin is in the
// full sensor coordinate system, which preserves CFA phase across tile edges.
// Output is interleaved linear RGB with NaN for unavailable samples.
std::vector<float> preprocessTile(
    const std::uint16_t* raw,
    int width,
    int height,
    int originX,
    int originY,
    const CfaPattern& pattern,
    const RawCalibration& calibration);

// DNG BlackLevelRepeatDim variant. The pattern is indexed in full-sensor
// coordinates, just like the CFA pattern, so tile boundaries preserve phase.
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
    const std::vector<float>& blackLevels);

// A conservative 3x3 edge-aware filter. Strong edges and compact bright peaks
// are retained; only low-contrast background samples are blended.
std::vector<float> conservativeDenoise(
    const float* input,
    int width,
    int height,
    float strength,
    float edgeThreshold);

}  // namespace astrocore

#endif  // ASTROCORE_PROCESSING_PREPROCESSING_H
