package com.researchatlas.papers;

record CrawlBoundary(
        int prevWorkMaxDepth,
        int futureWorkMaxDepth,
        int prevWorkFanOutL1,
        int prevWorkFanOutL2,
        int prevWorkFanOutL3,
        int futureWorkFanOutL1,
        int futureWorkFanOutL2,
        int futureWorkFanOutL3
) {
    static CrawlBoundary from(CrawlRequest request) {
        CrawlBoundary boundary = new CrawlBoundary(
                value(request.prevWorkMaxDepth(), 1), value(request.futureWorkMaxDepth(), 3),
                value(request.prevWorkFanOutL1(), 10), value(request.prevWorkFanOutL2(), 10),
                value(request.prevWorkFanOutL3(), 10), value(request.futureWorkFanOutL1(), 10),
                value(request.futureWorkFanOutL2(), 10), value(request.futureWorkFanOutL3(), 10));
        if (boundary.prevWorkMaxDepth < 0 || boundary.prevWorkMaxDepth > 3
                || boundary.futureWorkMaxDepth < 0 || boundary.futureWorkMaxDepth > 3) {
            throw new IllegalArgumentException("Maximum depth must be between 0 and 3.");
        }
        for (int fanOut : new int[]{boundary.prevWorkFanOutL1, boundary.prevWorkFanOutL2,
                boundary.prevWorkFanOutL3, boundary.futureWorkFanOutL1,
                boundary.futureWorkFanOutL2, boundary.futureWorkFanOutL3}) {
            if (fanOut < 1 || fanOut > 1000) {
                throw new IllegalArgumentException("Fan-out must be between 1 and 1000.");
            }
        }
        return boundary;
    }

    int maxDepth(String direction) {
        return direction.equals("prev") ? prevWorkMaxDepth : futureWorkMaxDepth;
    }

    int fanOut(String direction, int layer) {
        return switch (direction + layer) {
            case "prev1" -> prevWorkFanOutL1;
            case "prev2" -> prevWorkFanOutL2;
            case "prev3" -> prevWorkFanOutL3;
            case "future1" -> futureWorkFanOutL1;
            case "future2" -> futureWorkFanOutL2;
            case "future3" -> futureWorkFanOutL3;
            default -> throw new IllegalArgumentException("Unsupported crawl layer.");
        };
    }

    private static int value(Integer value, int fallback) {
        return value == null ? fallback : value;
    }
}

record CrawlRequest(
        String seedArxivId,
        Integer prevWorkMaxDepth,
        Integer futureWorkMaxDepth,
        Integer prevWorkFanOutL1,
        Integer prevWorkFanOutL2,
        Integer prevWorkFanOutL3,
        Integer futureWorkFanOutL1,
        Integer futureWorkFanOutL2,
        Integer futureWorkFanOutL3
) {}
