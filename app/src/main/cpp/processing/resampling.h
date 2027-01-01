#ifndef ASTROCORE_PROCESSING_RESAMPLING_H
#define ASTROCORE_PROCESSING_RESAMPLING_H

#include <vector>

#include "processing/analysis.h"

namespace astrocore {

// Resamples a moving-frame RGB tile into reference-frame coordinates. The
// input origin and output origin are expressed in their respective full-frame
// coordinate systems. Samples outside the input tile are NaN.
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
    const FrameTransform& transform);

}  // namespace astrocore

#endif  // ASTROCORE_PROCESSING_RESAMPLING_H
