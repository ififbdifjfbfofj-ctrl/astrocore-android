#include "processing/resampling.h"

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <limits>
#include <stdexcept>

namespace astrocore {
namespace {

float sampleChannel(
    const float* input,
    int inputWidth,
    int inputHeight,
    int inputOriginX,
    int inputOriginY,
    double x,
    double y,
    int channel) {
    if (!std::isfinite(x) || !std::isfinite(y) ||
        x < inputOriginX || y < inputOriginY ||
        x > static_cast<double>(inputOriginX) + inputWidth - 1.0 ||
        y > static_cast<double>(inputOriginY) + inputHeight - 1.0) {
        return std::numeric_limits<float>::quiet_NaN();
    }
    const double left = std::floor(x);
    const double top = std::floor(y);
    const int x0 = static_cast<int>(left);
    const int y0 = static_cast<int>(top);
    const int x1 = x0 + 1;
    const int y1 = y0 + 1;
    const double dx = x - left;
    const double dy = y - top;
    const double weights[4] = {
        (1.0 - dx) * (1.0 - dy),
        dx * (1.0 - dy),
        (1.0 - dx) * dy,
        dx * dy
    };
    const int xs[4] = {x0, x1, x0, x1};
    const int ys[4] = {y0, y0, y1, y1};
    double sum = 0.0;
    for (int corner = 0; corner < 4; ++corner) {
        const double weight = weights[corner];
        if (weight == 0.0) continue;
        if (xs[corner] < inputOriginX || xs[corner] >= inputOriginX + inputWidth ||
            ys[corner] < inputOriginY || ys[corner] >= inputOriginY + inputHeight) {
            return std::numeric_limits<float>::quiet_NaN();
        }
        const int localX = xs[corner] - inputOriginX;
        const int localY = ys[corner] - inputOriginY;
        const std::size_t index =
            (static_cast<std::size_t>(localY) * inputWidth + localX) * 3 + channel;
        const float value = input[index];
        if (!std::isfinite(value)) {
            return std::numeric_limits<float>::quiet_NaN();
        }
        sum += static_cast<double>(value) * weight;
    }
    return static_cast<float>(sum);
}

}  // namespace

std::vector<float> resampleTile(
    const float* input,
    int inputWidth,
    int inputHeight,
    int inputOriginX,
    int inputOriginY,
    int outputWidth,
    int outputHeight,
    int outputOriginX,
    int outputOriginY,
    const FrameTransform& transform) {
    if (input == nullptr || inputWidth <= 0 || inputHeight <= 0 ||
        outputWidth <= 0 || outputHeight <= 0 ||
        inputOriginX > std::numeric_limits<int>::max() - inputWidth ||
        inputOriginY > std::numeric_limits<int>::max() - inputHeight ||
        outputOriginX > std::numeric_limits<int>::max() - outputWidth ||
        outputOriginY > std::numeric_limits<int>::max() - outputHeight ||
        !std::isfinite(transform.translationX) || !std::isfinite(transform.translationY) ||
        !std::isfinite(transform.rotationRadians)) {
        throw std::invalid_argument("Invalid resampling input");
    }
    const std::size_t inputPixels = static_cast<std::size_t>(inputWidth) *
        static_cast<std::size_t>(inputHeight);
    const std::size_t outputPixels = static_cast<std::size_t>(outputWidth) *
        static_cast<std::size_t>(outputHeight);
    if (inputPixels / static_cast<std::size_t>(inputWidth) !=
            static_cast<std::size_t>(inputHeight) ||
        outputPixels / static_cast<std::size_t>(outputWidth) !=
            static_cast<std::size_t>(outputHeight) ||
        inputPixels > std::numeric_limits<std::size_t>::max() / 3 ||
        outputPixels > std::numeric_limits<std::size_t>::max() / 3) {
        throw std::invalid_argument("Resampling dimensions overflow");
    }

    const double cosine = std::cos(static_cast<double>(transform.rotationRadians));
    const double sine = std::sin(static_cast<double>(transform.rotationRadians));
    std::vector<float> output(outputPixels * 3, std::numeric_limits<float>::quiet_NaN());
    for (int y = 0; y < outputHeight; ++y) {
        for (int x = 0; x < outputWidth; ++x) {
            // Inverse of reference = R * moving + translation.
            const double referenceX = static_cast<double>(outputOriginX + x) -
                transform.translationX;
            const double referenceY = static_cast<double>(outputOriginY + y) -
                transform.translationY;
            const double movingX = cosine * referenceX + sine * referenceY;
            const double movingY = -sine * referenceX + cosine * referenceY;
            const std::size_t outputIndex =
                (static_cast<std::size_t>(y) * outputWidth + x) * 3;
            for (int channel = 0; channel < 3; ++channel) {
                output[outputIndex + channel] = sampleChannel(
                    input, inputWidth, inputHeight, inputOriginX, inputOriginY,
                    movingX, movingY, channel);
            }
        }
    }
    return output;
}

}  // namespace astrocore
