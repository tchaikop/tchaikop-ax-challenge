package com.tchaikop.sbb.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class MainController {

    @GetMapping("/")
    public String index() {
        return "index";
    }

    @GetMapping("/curriculum")
    public String curriculum() {
        return "curriculum";
    }

    @GetMapping("/roadmap")
    public String roadmap() {
        return "roadmap";
    }

    @GetMapping("/footprint")
    public String footprint() {
        return "footprint";
    }
}
