#include "camera/FullSizeSignal.h"

#include <cassert>
#include <cmath>
#include <iostream>

using namespace rawrcam::camera;

int main() {
    // 1/4267 at ISO 50 goes 0.4 EV shorter (about 1/5630).
    const int64_t shorter = fullSizeStillShutterNs(234327, 50, true, true, 20000);
    assert(std::abs(std::log2(234327.0 / double(shorter)) - kFullSizeSignalEv) < 0.001);
    // Any other lens, the user's own shutter, an ISO above the measured one and a flicker-length shutter stay.
    assert(fullSizeStillShutterNs(234327, 50, false, true, 20000) == 234327);
    assert(fullSizeStillShutterNs(234327, 50, true, false, 20000) == 234327);
    assert(fullSizeStillShutterNs(234327, 100, true, true, 20000) == 234327);
    assert(fullSizeStillShutterNs(10000000, 50, true, true, 20000) == 10000000);
    // Never under the sensor's shortest shutter, never longer than asked.
    assert(fullSizeStillShutterNs(22000, 50, true, true, 20000) == 20000);
    assert(fullSizeStillShutterNs(15000, 50, true, true, 20000) == 15000);
    // The shortened still counts as the request, so it gets the viewfinder's gain.
    const double request = std::log2(234327.0 * 50.0), still = std::log2(double(shorter) * 50.0);
    assert(std::abs(fullSizeMatchedLogExposure(still, request, true) - request) < 0.001);
    assert(fullSizeMatchedLogExposure(still, request, false) == still);
    // A still at the request, and one at an exposure of its own, are left as they are.
    assert(fullSizeMatchedLogExposure(request, request, true) == request);
    assert(fullSizeMatchedLogExposure(request - 2.0, request, true) == request - 2.0);
    assert(fullSizeMatchedLogExposure(request + 1.0, request, true) == request + 1.0);
    std::cout << "full_size_signal_test passed\n";
    return 0;
}
