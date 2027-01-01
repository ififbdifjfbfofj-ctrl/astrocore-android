#ifndef ASTROCORE_PROCESSING_ANALYSIS_H
#define ASTROCORE_PROCESSING_ANALYSIS_H

#include <vector>

namespace astrocore {

struct Star {
    float x;
    float y;
    float signalToNoise;
};

// Maps a moving-frame coordinate to the reference frame:
// reference = rotation * moving + translation.
struct FrameTransform {
    float translationX;
    float translationY;
    float rotationRadians;
};

struct AlignmentResult {
    FrameTransform transform;
    float residualPixels;
    int inlierCount;
};

// Detects compact, high-SNR peaks in a single-channel linear image.
std::vector<Star> detectStars(
    const float* input,
    int width,
    int height,
    float thresholdSigma,
    int minRadius,
    int maxRadius,
    int maxStars);

// Estimates a translation/rotation-only similarity transform from star matches.
AlignmentResult estimateTransform(
    const std::vector<Star>& reference,
    const std::vector<Star>& moving,
    float maxRotationDegrees,
    float maxTranslationPixels,
    float tolerancePixels);

}  // namespace astrocore

#endif  // ASTROCORE_PROCESSING_ANALYSIS_H
