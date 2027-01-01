#ifndef ASTROCORE_PROCESSING_RENDERING_H
#define ASTROCORE_PROCESSING_RENDERING_H

#include <cstddef>
#include <cstdint>
#include <vector>

namespace astrocore {

struct RenderSettings {
    float blackPoint;
    float whitePoint;
    float exposure;
    float whiteBalanceR;
    float whiteBalanceG;
    float whiteBalanceB;
    float gamma;
};

// Input is interleaved linear RGB. Output is packed 0xAARRGGBB pixels.
std::vector<std::uint32_t> renderTile(
    const float* input,
    int width,
    int height,
    const RenderSettings& settings);

}  // namespace astrocore

#endif  // ASTROCORE_PROCESSING_RENDERING_H
