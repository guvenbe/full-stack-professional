package com.amigoscode.assistant.activity;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@RestController
@RequestMapping("/api/v1/assistant/activity")
public class ActivityController {

    private final ActivityService activityService;

    public ActivityController(ActivityService activityService) {
        this.activityService = activityService;
    }

    /** GET /api/v1/assistant/activity/search?q=who left recently&limit=5 */
    @GetMapping("/search")
    public List<ActivityHit> search(@RequestParam("q") String q,
                                    @RequestParam(name = "limit", defaultValue = "5") int limit) {
        if (q.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "q must not be blank");
        }
        return activityService.search(q.strip(), Math.clamp(limit, 1, 50));
    }
}
