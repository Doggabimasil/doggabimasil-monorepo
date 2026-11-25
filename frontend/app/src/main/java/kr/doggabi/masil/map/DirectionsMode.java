package kr.doggabi.masil.map;

import kr.doggabi.masil.R;

enum DirectionsMode {
    WALK("walk", R.string.directions_walk, R.drawable.route_map_walking, 13,
            R.string.directions_preview_walk_meta, R.string.directions_preview_walk_summary,
            R.string.directions_preview_walk_steps, R.string.directions_preview_walk_legend),
    DRIVE("car", R.string.directions_drive, R.drawable.route_map_driving, 6,
            R.string.directions_preview_drive_meta, R.string.directions_preview_drive_summary,
            R.string.directions_preview_drive_steps, R.string.directions_preview_drive_legend),
    TRANSIT("public", R.string.directions_transit, R.drawable.route_map_transit, 18,
            R.string.directions_preview_transit_meta, R.string.directions_preview_transit_summary,
            R.string.directions_preview_transit_steps, R.string.directions_preview_transit_legend);

    final String naverRoute;
    final int label, examplePath, exampleMinutes, exampleMeta, exampleSummary, exampleSteps, exampleLegend;

    DirectionsMode(String naverRoute, int label, int examplePath, int exampleMinutes,
                   int exampleMeta, int exampleSummary, int exampleSteps, int exampleLegend) {
        this.naverRoute = naverRoute;
        this.label = label;
        this.examplePath = examplePath;
        this.exampleMinutes = exampleMinutes;
        this.exampleMeta = exampleMeta;
        this.exampleSummary = exampleSummary;
        this.exampleSteps = exampleSteps;
        this.exampleLegend = exampleLegend;
    }
}
