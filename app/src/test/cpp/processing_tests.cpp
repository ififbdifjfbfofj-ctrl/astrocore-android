#include <algorithm>
#include <cmath>
#include <cstdint>
#include <iostream>
#include <limits>
#include <stdexcept>
#include <vector>

#include "processing/analysis.h"
#include "processing/preprocessing.h"
#include "processing/rendering.h"
#include "processing/resampling.h"
#include "processing/stacking.h"

namespace {

void check(bool condition, const char* message) {
    if (!condition) {
        throw std::runtime_error(message);
    }
}

bool near(float left, float right, float tolerance = 1.0e-5f) {
    return std::abs(left - right) <= tolerance;
}

template <typename Function>
void expectInvalid(Function function) {
    bool threw = false;
    try {
        function();
    } catch (const std::invalid_argument&) {
        threw = true;
    }
    check(threw, "expected invalid-argument rejection");
}

void testAverageAndInvalidPixels() {
    const float nan = std::numeric_limits<float>::quiet_NaN();
    const std::vector<float> input{
        1.0f, 2.0f, 3.0f, 4.0f, 5.0f, 6.0f,
        3.0f, nan, 5.0f, 8.0f, 7.0f, 6.0f
    };
    const auto output = astrocore::stackTile(
        input.data(), 2, 2, 1, astrocore::StackMode::Average, 2.0f);
    check(output.size() == 6, "average output size");
    check(near(output[0], 2.0f), "average first pixel");
    check(near(output[1], 2.0f), "NaN pixel must be excluded");
    check(near(output[2], 4.0f), "average third channel");
    check(near(output[3], 6.0f), "average fourth pixel");
}

void testMedianAndSigmaClipping() {
    const std::vector<float> medianValues{
        1.0f, 10.0f, 100.0f,
        2.0f, 20.0f, 200.0f,
        3.0f, 30.0f, 300.0f,
        4.0f, 40.0f, 400.0f
    };
    const auto medianResult = astrocore::stackTile(
        medianValues.data(), 4, 1, 1, astrocore::StackMode::Median, 2.0f);
    check(near(medianResult[0], 2.5f), "even median");
    check(near(medianResult[1], 25.0f), "even median green");
    check(near(medianResult[2], 250.0f), "even median blue");

    const std::vector<float> values{
        1.0f, 1.0f, 1.0f,
        1.0f, 1.0f, 1.0f,
        1.0f, 1.0f, 1.0f,
        100.0f, 100.0f, 100.0f
    };
    const auto output = astrocore::stackTile(
        values.data(), 4, 1, 1, astrocore::StackMode::SigmaClippedAverage, 1.0f);
    check(near(output[0], 1.0f), "sigma-clipped outlier rejection");
}

void testInvalidStacking() {
    const float values[] = {1.0f, 1.0f, 1.0f, 2.0f, 2.0f, 2.0f};
    auto rejects = [&] {
        astrocore::stackTile(values, 2, 1, 1, astrocore::StackMode::SigmaClippedAverage, 0.0f);
    };
    expectInvalid(rejects);
}

void testRawCalibrationAndCfa() {
    // A 4x4 RGGB mosaic with constant channel values makes the expected
    // calibrated RGB values independent of the interpolation kernel.
    std::vector<std::uint16_t> raw(16);
    const int pattern[] = {0, 1, 1, 2};
    for (int y = 0; y < 4; ++y) {
        for (int x = 0; x < 4; ++x) {
            const int color = pattern[(y % 2) * 2 + (x % 2)];
            raw[y * 4 + x] = static_cast<std::uint16_t>(1000 + color * 1000);
        }
    }
    const auto rgb = astrocore::preprocessTile(
        raw.data(), 4, 4, 0, 0,
        astrocore::CfaPattern{2, 2, std::vector<int>(pattern, pattern + 4)},
        astrocore::RawCalibration{1000.0f, 9000.0f, 1.0f, 1.0f, 1.0f});
    check(rgb.size() == 48, "preprocessed RGB size");
    check(near(rgb[0], 0.0f), "red black-level subtraction");
    check(near(rgb[1], 0.125f), "green linear calibration");
    check(near(rgb[2], 0.25f), "blue black-level subtraction");
}

void testBlackLevelPattern() {
    const int pattern[] = {0, 1, 1, 2};
    const float blackLevels[] = {100.0f, 200.0f, 300.0f, 400.0f};
    std::vector<std::uint16_t> raw(16);
    for (int y = 0; y < 4; ++y) {
        for (int x = 0; x < 4; ++x) {
            const int phase = (y % 2) * 2 + (x % 2);
            raw[y * 4 + x] = static_cast<std::uint16_t>((blackLevels[phase] + 1000.0f) * 0.5f);
        }
    }
    const auto rgb = astrocore::preprocessTileWithBlackPattern(
        raw.data(), 4, 4, 0, 0,
        astrocore::CfaPattern{2, 2, std::vector<int>(pattern, pattern + 4)},
        astrocore::RawCalibration{0.0f, 1000.0f, 1.0f, 1.0f, 1.0f},
        2, 2, std::vector<float>(blackLevels, blackLevels + 4));
    check(rgb.size() == 48, "black-pattern RGB size");
    for (float value : rgb) {
        check(near(value, 0.5f), "per-phase black-level normalization");
    }
}

void testStarDetectionAndAlignment() {
    constexpr int width = 48;
    constexpr int height = 48;
    std::vector<float> reference(width * height, 100.0f);
    std::vector<float> moving(width * height, 100.0f);
    const float points[][2] = {{8.0f, 9.0f}, {35.0f, 10.0f}, {12.0f, 36.0f}};
    constexpr float translationX = 2.0f;
    constexpr float translationY = -1.0f;
    for (const auto& point : points) {
        const int referenceX = static_cast<int>(point[0]);
        const int referenceY = static_cast<int>(point[1]);
        const int movingX = referenceX - static_cast<int>(translationX);
        const int movingY = referenceY - static_cast<int>(translationY);
        reference[referenceY * width + referenceX] = 10000.0f;
        moving[movingY * width + movingX] = 10000.0f;
    }
    const auto referenceStars = astrocore::detectStars(reference.data(), width, height, 8.0f, 2, 3, 20);
    const auto movingStars = astrocore::detectStars(moving.data(), width, height, 8.0f, 2, 3, 20);
    check(referenceStars.size() == 3, "three synthetic reference stars");
    check(movingStars.size() == 3, "three synthetic moving stars");
    const astrocore::AlignmentResult alignment = astrocore::estimateTransform(
        referenceStars, movingStars, 1.0f, 20.0f, 0.5f);
    check(alignment.inlierCount == 3, "all synthetic stars must be inliers");
    check(near(alignment.transform.translationX, translationX, 0.05f), "translation X ground truth");
    check(near(alignment.transform.translationY, translationY, 0.05f), "translation Y ground truth");
    check(near(alignment.transform.rotationRadians, 0.0f, 0.001f), "zero-rotation ground truth");
    check(alignment.residualPixels < 0.05f, "alignment residual");
}

void testRotationAlignmentGroundTruth() {
    const std::vector<astrocore::Star> reference{
        {8.0f, 9.0f, 20.0f}, {35.0f, 10.0f, 20.0f},
        {12.0f, 36.0f, 20.0f}, {38.0f, 35.0f, 20.0f}
    };
    const float expectedRotation = 0.08f;
    const float expectedX = 2.0f;
    const float expectedY = -1.0f;
    const float cosine = std::cos(expectedRotation);
    const float sine = std::sin(expectedRotation);
    std::vector<astrocore::Star> moving;
    for (const auto& star : reference) {
        const float dx = star.x - expectedX;
        const float dy = star.y - expectedY;
        moving.push_back(astrocore::Star{
            cosine * dx + sine * dy,
            -sine * dx + cosine * dy,
            star.signalToNoise
        });
    }
    const auto result = astrocore::estimateTransform(reference, moving, 10.0f, 20.0f, 0.05f);
    check(result.inlierCount == 4, "rotated synthetic stars must all be inliers");
    check(near(result.transform.rotationRadians, expectedRotation, 0.001f), "rotation ground truth");
    check(near(result.transform.translationX, expectedX, 0.05f), "rotated translation X");
    check(near(result.transform.translationY, expectedY, 0.05f), "rotated translation Y");
}

void testAlignmentFailureIsExplicit() {
    const std::vector<astrocore::Star> reference{{1.0f, 1.0f, 10.0f}, {10.0f, 1.0f, 10.0f}};
    const std::vector<astrocore::Star> moving{{30.0f, 30.0f, 10.0f}, {40.0f, 30.0f, 10.0f}};
    bool threw = false;
    try {
        astrocore::estimateTransform(reference, moving, 1.0f, 5.0f, 0.5f);
    } catch (const std::runtime_error&) {
        threw = true;
    }
    check(threw, "unsupported alignment must fail instead of returning identity");
}

void testBilinearResampling() {
    // One moving tile with a known linear ramp. A zero transform must reproduce
    // its exact samples, including its right and bottom border.
    const std::vector<float> input{
        0.0f, 1.0f, 2.0f,
        10.0f, 11.0f, 12.0f,
        20.0f, 21.0f, 22.0f
    };
    const astrocore::FrameTransform identity{0.0f, 0.0f, 0.0f};
    const auto output = astrocore::resampleTile(
        input.data(), 3, 1, 0, 0, 3, 1, 0, 0, identity);
    check(output.size() == input.size(), "resample output size");
    for (std::size_t index = 0; index < input.size(); ++index) {
        check(near(output[index], input[index]), "identity/border resampling");
    }

    const std::vector<float> ramp{
        0.0f, 0.0f, 0.0f, 10.0f, 10.0f, 10.0f,
        20.0f, 20.0f, 20.0f, 30.0f, 30.0f, 30.0f
    };
    const auto halfPixel = astrocore::resampleTile(
        ramp.data(), 2, 2, 0, 0, 1, 1, 1, 1, {0.5f, 0.5f, 0.0f});
    check(near(halfPixel[0], 15.0f), "bilinear interpolation ground truth");

    const auto outside = astrocore::resampleTile(
        ramp.data(), 2, 2, 0, 0, 1, 1, 10, 10, identity);
    check(std::isnan(outside[0]), "out-of-tile sample must remain invalid");
}

void testConservativeDenoiseAndRender() {
    const std::vector<float> input{
        0.0f, 0.0f, 0.0f, 1.0f, 1.0f, 1.0f,
        0.0f, 0.0f, 0.0f, 100.0f, 100.0f, 100.0f
    };
    const auto denoised = astrocore::conservativeDenoise(input.data(), 2, 2, 0.25f, 0.08f);
    check(denoised.size() == input.size(), "denoise output size");
    check(near(denoised[9], 100.0f), "edge-preserving denoise");

    const astrocore::RenderSettings settings{0.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f};
    const std::vector<float> linear{0.5f, 0.25f, 0.1f};
    const auto rendered = astrocore::renderTile(linear.data(), 1, 1, settings);
    check(rendered.size() == 1, "render output size");
    check((rendered[0] & 0xFF000000u) == 0xFF000000u, "render alpha");
    check((rendered[0] & 0x00FFFFFFu) != 0, "render must contain image data");
    const auto clipped = astrocore::renderTile(linear.data(), 1, 1, {0.0f, 0.01f, 1.0f, 1.0f, 1.0f, 1.0f, 1.0f});
    check((clipped[0] & 0x00FFFFFFu) == 0x00FFFFFFu, "highlights must clamp before gamma");
}

void testNumericalStability() {
    const std::vector<float> large{1.0e20f, 1.0e20f, 1.0e20f, 1.0e20f, 1.0e20f, 1.0e20f};
    const auto stacked = astrocore::stackTile(
        large.data(), 2, 1, 1, astrocore::StackMode::Average, 2.0f);
    check(near(stacked[0], 1.0e20f, 1.0e15f), "large-value average must not overflow");
}

}  // namespace

int main() {
    try {
        testAverageAndInvalidPixels();
        testMedianAndSigmaClipping();
        testInvalidStacking();
        testRawCalibrationAndCfa();
        testBlackLevelPattern();
        testStarDetectionAndAlignment();
        testRotationAlignmentGroundTruth();
        testAlignmentFailureIsExplicit();
        testBilinearResampling();
        testConservativeDenoiseAndRender();
        testNumericalStability();
        std::cout << "AstroCore native processing tests passed" << std::endl;
        return 0;
    } catch (const std::exception& error) {
        std::cerr << "Native processing test failure: " << error.what() << std::endl;
        return 1;
    }
}
