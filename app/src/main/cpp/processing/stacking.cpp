#include "processing/stacking.h"

#include <algorithm>
#include <cmath>
#include <limits>
#include <stdexcept>

namespace astrocore {
namespace {

float average(const std::vector<float>& values) {
    double sum = 0.0;
    for (float value : values) {
        sum += static_cast<double>(value);
    }
    return static_cast<float>(sum / static_cast<double>(values.size()));
}

float sigmaClippedAverage(std::vector<float> values, float sigma) {
    if (values.size() < 3) {
        return average(values);
    }
    const double mean = [&values]() {
        double sum = 0.0;
        for (float value : values) {
            sum += static_cast<double>(value);
        }
        return sum / static_cast<double>(values.size());
    }();
    double squaredDifference = 0.0;
    for (float value : values) {
        const double difference = static_cast<double>(value) - mean;
        squaredDifference += difference * difference;
    }
    const double standardDeviation = std::sqrt(
        squaredDifference / static_cast<double>(values.size()));
    if (standardDeviation <= 1.0e-12) {
        return static_cast<float>(mean);
    }

    std::vector<float> retained;
    retained.reserve(values.size());
    for (float value : values) {
        if (std::abs(static_cast<double>(value) - mean) <=
            static_cast<double>(sigma) * standardDeviation) {
            retained.push_back(value);
        }
    }
    // Always retain at least the central value rather than returning an invalid pixel.
    if (retained.empty()) {
        retained.push_back(values[values.size() / 2]);
    }
    return average(retained);
}

}  // namespace

std::vector<float> stackTile(
    const float* input,
    std::size_t frameCount,
    int width,
    int height,
    StackMode mode,
    float sigma) {
    if (input == nullptr || frameCount == 0 || width <= 0 || height <= 0 ||
        (mode != StackMode::Average && mode != StackMode::Median &&
         mode != StackMode::SigmaClippedAverage)) {
        throw std::invalid_argument("Invalid stacking input");
    }
    if (mode == StackMode::SigmaClippedAverage && (!std::isfinite(sigma) || sigma <= 0.0f)) {
        throw std::invalid_argument("Sigma must be positive and finite");
    }
    const std::size_t pixelCount = static_cast<std::size_t>(width) *
        static_cast<std::size_t>(height);
    if (pixelCount / static_cast<std::size_t>(width) != static_cast<std::size_t>(height) ||
        pixelCount > std::numeric_limits<std::size_t>::max() / 3) {
        throw std::invalid_argument("Stacking dimensions overflow");
    }
    const std::size_t outputSize = pixelCount * 3;

    std::vector<float> output(outputSize, std::numeric_limits<float>::quiet_NaN());
    std::vector<float> values;
    values.reserve(frameCount);
    for (std::size_t pixel = 0; pixel < pixelCount; ++pixel) {
        for (std::size_t channel = 0; channel < 3; ++channel) {
            values.clear();
            for (std::size_t frame = 0; frame < frameCount; ++frame) {
                const std::size_t index = (frame * pixelCount + pixel) * 3 + channel;
                const float value = input[index];
                if (std::isfinite(value)) {
                    values.push_back(value);
                }
            }
            if (values.empty()) {
                continue;
            }
            float result = 0.0f;
            switch (mode) {
                case StackMode::Average:
                    result = average(values);
                    break;
                case StackMode::Median: {
                    std::sort(values.begin(), values.end());
                    const std::size_t middle = values.size() / 2;
                    result = values.size() % 2 == 0
                        ? static_cast<float>((static_cast<double>(values[middle - 1]) +
                            static_cast<double>(values[middle])) / 2.0)
                        : values[middle];
                    break;
                }
                case StackMode::SigmaClippedAverage:
                    result = sigmaClippedAverage(values, sigma);
                    break;
            }
            output[pixel * 3 + channel] = result;
        }
    }
    return output;
}

}  // namespace astrocore
