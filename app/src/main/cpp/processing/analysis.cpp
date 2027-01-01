#include "processing/analysis.h"

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <limits>
#include <numeric>
#include <stdexcept>
#include <utility>

namespace astrocore {
namespace {

float median(std::vector<float> values) {
    if (values.empty()) {
        return 0.0f;
    }
    const std::size_t middle = values.size() / 2;
    std::nth_element(values.begin(), values.begin() + middle, values.end());
    const float upper = values[middle];
    if (values.size() % 2 != 0) {
        return upper;
    }
    const float lower = *std::max_element(values.begin(), values.begin() + middle);
    return (lower + upper) * 0.5f;
}

struct Candidate {
    float x;
    float y;
    float peak;
    float snr;
};

float distance(float ax, float ay, float bx, float by) {
    return std::hypot(static_cast<double>(ax - bx), static_cast<double>(ay - by));
}

FrameTransform transformFromPair(
    const Star& movingA,
    const Star& movingB,
    const Star& referenceA,
    const Star& referenceB) {
    const float movingAngle = std::atan2(
        static_cast<double>(movingB.y - movingA.y),
        static_cast<double>(movingB.x - movingA.x));
    const float referenceAngle = std::atan2(
        static_cast<double>(referenceB.y - referenceA.y),
        static_cast<double>(referenceB.x - referenceA.x));
    const float rotation = referenceAngle - movingAngle;
    const float cosine = std::cos(rotation);
    const float sine = std::sin(rotation);
    const float rotatedX = cosine * movingA.x - sine * movingA.y;
    const float rotatedY = sine * movingA.x + cosine * movingA.y;
    return FrameTransform{
        referenceA.x - rotatedX,
        referenceA.y - rotatedY,
        rotation
    };
}

void applyTransform(const FrameTransform& transform, float x, float y, float* outX, float* outY) {
    const float cosine = std::cos(transform.rotationRadians);
    const float sine = std::sin(transform.rotationRadians);
    *outX = cosine * x - sine * y + transform.translationX;
    *outY = sine * x + cosine * y + transform.translationY;
}

struct MatchScore {
    int inliers = 0;
    double squaredResidual = 0.0;
};

MatchScore scoreTransform(
    const FrameTransform& transform,
    const std::vector<Star>& reference,
    const std::vector<Star>& moving,
    float tolerance) {
    std::vector<std::pair<float, std::pair<int, int>>> matches;
    for (std::size_t movingIndex = 0; movingIndex < moving.size(); ++movingIndex) {
        float x = 0.0f;
        float y = 0.0f;
        applyTransform(transform, moving[movingIndex].x, moving[movingIndex].y, &x, &y);
        for (std::size_t referenceIndex = 0; referenceIndex < reference.size(); ++referenceIndex) {
            const float residual = distance(
                x, y, reference[referenceIndex].x, reference[referenceIndex].y);
            if (residual <= tolerance) {
                matches.push_back({residual, {static_cast<int>(movingIndex), static_cast<int>(referenceIndex)}});
            }
        }
    }
    std::sort(matches.begin(), matches.end(), [](const auto& left, const auto& right) {
        return left.first < right.first;
    });
    std::vector<bool> usedMoving(moving.size(), false);
    std::vector<bool> usedReference(reference.size(), false);
    MatchScore score;
    for (const auto& match : matches) {
        const int movingIndex = match.second.first;
        const int referenceIndex = match.second.second;
        if (usedMoving[movingIndex] || usedReference[referenceIndex]) {
            continue;
        }
        usedMoving[movingIndex] = true;
        usedReference[referenceIndex] = true;
        ++score.inliers;
        score.squaredResidual += static_cast<double>(match.first) * match.first;
    }
    return score;
}

bool validTransform(
    const FrameTransform& transform,
    float maxRotation,
    float maxTranslation) {
    return std::isfinite(transform.translationX) && std::isfinite(transform.translationY) &&
        std::isfinite(transform.rotationRadians) &&
        std::abs(transform.rotationRadians) <= maxRotation &&
        std::hypot(
            static_cast<double>(transform.translationX),
            static_cast<double>(transform.translationY)) <= maxTranslation;
}

}  // namespace

std::vector<Star> detectStars(
    const float* input,
    int width,
    int height,
    float thresholdSigma,
    int minRadius,
    int maxRadius,
    int maxStars) {
    if (input == nullptr || width <= 0 || height <= 0 ||
        !std::isfinite(thresholdSigma) || thresholdSigma <= 0.0f ||
        minRadius < 1 || maxRadius < minRadius || maxStars <= 0) {
        throw std::invalid_argument("Invalid star detection arguments");
    }
    const std::size_t pixelCount = static_cast<std::size_t>(width) *
        static_cast<std::size_t>(height);
    if (pixelCount / static_cast<std::size_t>(width) != static_cast<std::size_t>(height)) {
        throw std::invalid_argument("Star detection dimensions overflow");
    }

    std::vector<float> finiteValues;
    finiteValues.reserve(pixelCount);
    for (std::size_t index = 0; index < pixelCount; ++index) {
        if (std::isfinite(input[index])) {
            finiteValues.push_back(input[index]);
        }
    }
    if (finiteValues.size() < 9) {
        return {};
    }
    const float background = median(finiteValues);
    std::vector<float> deviations;
    deviations.reserve(finiteValues.size());
    for (float value : finiteValues) {
        deviations.push_back(std::abs(value - background));
    }
    float noise = median(deviations) * 1.4826f;
    if (!(noise > 1.0e-6f)) {
        // Noiseless synthetic images and very clean sensors still need a finite
        // threshold. This is an numerical floor, not a fabricated signal level.
        noise = 1.0e-6f;
    }
    const float threshold = background + thresholdSigma * noise;
    std::vector<Candidate> candidates;
    const int searchRadius = std::max(1, std::min(3, maxRadius));
    for (int y = searchRadius; y < height - searchRadius; ++y) {
        for (int x = searchRadius; x < width - searchRadius; ++x) {
            const float peak = input[static_cast<std::size_t>(y) * width + x];
            if (!std::isfinite(peak) || peak <= threshold) {
                continue;
            }
            bool isMaximum = true;
            for (int dy = -1; dy <= 1 && isMaximum; ++dy) {
                for (int dx = -1; dx <= 1; ++dx) {
                    if (dx == 0 && dy == 0) continue;
                    const float neighbor = input[
                        static_cast<std::size_t>(y + dy) * width + x + dx];
                    if (std::isfinite(neighbor) && neighbor > peak) {
                        isMaximum = false;
                        break;
                    }
                }
            }
            if (!isMaximum) continue;

            double weightedX = 0.0;
            double weightedY = 0.0;
            double weightSum = 0.0;
            for (int dy = -searchRadius; dy <= searchRadius; ++dy) {
                for (int dx = -searchRadius; dx <= searchRadius; ++dx) {
                    const float value = input[
                        static_cast<std::size_t>(y + dy) * width + x + dx];
                    if (!std::isfinite(value)) continue;
                    const float weight = std::max(0.0f, value - background);
                    weightedX += static_cast<double>(x + dx) * weight;
                    weightedY += static_cast<double>(y + dy) * weight;
                    weightSum += weight;
                }
            }
            if (weightSum <= 0.0) continue;
            const float snr = (peak - background) / noise;
            candidates.push_back(Candidate{
                static_cast<float>(weightedX / weightSum),
                static_cast<float>(weightedY / weightSum),
                peak,
                snr
            });
        }
    }
    std::sort(candidates.begin(), candidates.end(), [](const Candidate& left, const Candidate& right) {
        if (left.peak != right.peak) return left.peak > right.peak;
        return left.snr > right.snr;
    });

    std::vector<Star> stars;
    for (const Candidate& candidate : candidates) {
        bool tooClose = false;
        for (const Star& star : stars) {
            if (distance(candidate.x, candidate.y, star.x, star.y) < minRadius) {
                tooClose = true;
                break;
            }
        }
        if (tooClose) continue;
        stars.push_back(Star{candidate.x, candidate.y, candidate.snr});
        if (static_cast<int>(stars.size()) >= maxStars) break;
    }
    return stars;
}

AlignmentResult estimateTransform(
    const std::vector<Star>& reference,
    const std::vector<Star>& moving,
    float maxRotationDegrees,
    float maxTranslationPixels,
    float tolerancePixels) {
    if (reference.size() < 2 || moving.size() < 2 ||
        !std::isfinite(maxRotationDegrees) || !std::isfinite(maxTranslationPixels) ||
        !std::isfinite(tolerancePixels) || maxRotationDegrees < 0.0f ||
        maxTranslationPixels < 0.0f || tolerancePixels <= 0.0f) {
        throw std::invalid_argument("At least two stars and valid alignment limits are required");
    }
    const auto validStars = [](const std::vector<Star>& stars) {
        return std::all_of(stars.begin(), stars.end(), [](const Star& star) {
            return std::isfinite(star.x) && std::isfinite(star.y) &&
                std::isfinite(star.signalToNoise);
        });
    };
    if (!validStars(reference) || !validStars(moving)) {
        throw std::invalid_argument("Star coordinates and confidence values must be finite");
    }
    const float maxRotation = maxRotationDegrees *
        (3.14159265358979323846f / 180.0f);
    FrameTransform bestTransform{0.0f, 0.0f, 0.0f};
    MatchScore bestScore;
    bool found = false;
    std::size_t candidateCount = 0;
    constexpr std::size_t maxCandidates = 4000;

    auto consider = [&](const FrameTransform& transform) {
        if (!validTransform(transform, maxRotation, maxTranslationPixels)) return;
        const MatchScore score = scoreTransform(transform, reference, moving, tolerancePixels);
        if (score.inliers < 2) return;
        if (!found || score.inliers > bestScore.inliers ||
            (score.inliers == bestScore.inliers &&
             score.squaredResidual < bestScore.squaredResidual)) {
            found = true;
            bestScore = score;
            bestTransform = transform;
        }
    };

    // Pair-based RANSAC-style candidates avoid assuming star ordering. Distance
    // compatibility prunes implausible correspondences before scoring.
    for (std::size_t referenceA = 0; referenceA < reference.size() && candidateCount < maxCandidates; ++referenceA) {
        for (std::size_t referenceB = referenceA + 1;
             referenceB < reference.size() && candidateCount < maxCandidates; ++referenceB) {
            const float referenceDistance = distance(
                reference[referenceA].x, reference[referenceA].y,
                reference[referenceB].x, reference[referenceB].y);
            if (referenceDistance < 1.0e-3f) continue;
            for (std::size_t movingA = 0; movingA < moving.size() && candidateCount < maxCandidates; ++movingA) {
                for (std::size_t movingB = movingA + 1;
                     movingB < moving.size() && candidateCount < maxCandidates; ++movingB) {
                    const float movingDistance = distance(
                        moving[movingA].x, moving[movingA].y,
                        moving[movingB].x, moving[movingB].y);
                    if (movingDistance < 1.0e-3f) continue;
                    const float distanceError = std::abs(referenceDistance - movingDistance);
                    if (distanceError > std::max(2.0f, tolerancePixels * 2.0f)) continue;
                    consider(transformFromPair(
                        moving[movingA], moving[movingB],
                        reference[referenceA], reference[referenceB]));
                    // Also consider the reversed correspondence; this matters
                    // when a field contains several similarly spaced stars.
                    consider(transformFromPair(
                        moving[movingA], moving[movingB],
                        reference[referenceB], reference[referenceA]));
                    candidateCount += 2;
                }
            }
        }
    }

    if (!found) {
        throw std::runtime_error("No consistent translation/rotation star match was found");
    }
    return AlignmentResult{
        bestTransform,
        static_cast<float>(std::sqrt(bestScore.squaredResidual / bestScore.inliers)),
        bestScore.inliers
    };
}

}  // namespace astrocore
