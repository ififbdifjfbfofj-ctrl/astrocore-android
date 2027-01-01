#include "processing/rendering.h"

#include <algorithm>
#include <cmath>
#include <limits>
#include <stdexcept>

namespace astrocore {
namespace {

std::uint8_t toByte(float value) {
    const float clamped = std::max(0.0f, std::min(1.0f, value));
    return static_cast<std::uint8_t>(std::lround(clamped * 255.0f));
}

float toneMap(float linearValue, const RenderSettings& settings, float gain) {
    if (!std::isfinite(linearValue)) {
        return 0.0f;
    }
    const float range = settings.whitePoint - settings.blackPoint;
    float value = (linearValue * gain * settings.exposure - settings.blackPoint) / range;
    value = std::max(0.0f, std::min(1.0f, value));
    return std::pow(value, 1.0f / settings.gamma);
}

}  // namespace

std::vector<std::uint32_t> renderTile(
    const float* input,
    int width,
    int height,
    const RenderSettings& settings) {
    if (input == nullptr || width <= 0 || height <= 0) {
        throw std::invalid_argument("Invalid rendering input");
    }
    if (!std::isfinite(settings.blackPoint) || !std::isfinite(settings.whitePoint) ||
        !std::isfinite(settings.exposure) || !std::isfinite(settings.gamma) ||
        settings.whitePoint <= settings.blackPoint || settings.exposure <= 0.0f ||
        settings.gamma <= 0.0f || !std::isfinite(settings.whiteBalanceR) ||
        !std::isfinite(settings.whiteBalanceG) || !std::isfinite(settings.whiteBalanceB) ||
        settings.whiteBalanceR <= 0.0f || settings.whiteBalanceG <= 0.0f ||
        settings.whiteBalanceB <= 0.0f) {
        throw std::invalid_argument("Invalid rendering settings");
    }
    const std::size_t pixelCount = static_cast<std::size_t>(width) *
        static_cast<std::size_t>(height);
    if (pixelCount / static_cast<std::size_t>(width) != static_cast<std::size_t>(height) ||
        pixelCount > std::numeric_limits<std::size_t>::max() / 3) {
        throw std::invalid_argument("Rendering dimensions overflow");
    }

    std::vector<std::uint32_t> output(pixelCount);
    for (std::size_t pixel = 0; pixel < pixelCount; ++pixel) {
        const float red = toneMap(input[pixel * 3], settings, settings.whiteBalanceR);
        const float green = toneMap(input[pixel * 3 + 1], settings, settings.whiteBalanceG);
        const float blue = toneMap(input[pixel * 3 + 2], settings, settings.whiteBalanceB);
        output[pixel] = 0xFF000000u |
            (static_cast<std::uint32_t>(toByte(red)) << 16) |
            (static_cast<std::uint32_t>(toByte(green)) << 8) |
            static_cast<std::uint32_t>(toByte(blue));
    }
    return output;
}

}  // namespace astrocore
