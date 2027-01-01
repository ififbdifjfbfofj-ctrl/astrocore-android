#ifndef ASTROCORE_PROCESSING_STACKING_H
#define ASTROCORE_PROCESSING_STACKING_H

#include <cstddef>
#include <vector>

namespace astrocore {

enum class StackMode : int {
    Average = 0,
    Median = 1,
    SigmaClippedAverage = 2
};

// Input is frame-major interleaved RGB: frame * width * height * 3 + pixel * 3 + channel.
// NaN values represent invalid pixels and are excluded from the result.
std::vector<float> stackTile(
    const float* input,
    std::size_t frameCount,
    int width,
    int height,
    StackMode mode,
    float sigma
);

}  // namespace astrocore

#endif  // ASTROCORE_PROCESSING_STACKING_H
