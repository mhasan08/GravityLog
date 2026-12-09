package org.diygravity.gravitylog;

final class GravityStats {
    int count;
    double mean;
    private double squaredDeviation;

    void add(double x, double y, double z) {
        double magnitude = Math.sqrt(x * x + y * y + z * z);
        if (!Double.isFinite(magnitude)) return;
        count++;
        double delta = magnitude - mean;
        mean += delta / count;
        squaredDeviation += delta * (magnitude - mean);
    }

    double sampleSd() {
        return Math.sqrt(Math.max(0, squaredDeviation / (count - 1)));
    }
}
