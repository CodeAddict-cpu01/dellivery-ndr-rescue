package com.dellivery.ndrrescue.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class WebHomeController {
    @GetMapping("/")
    public String home() {
        return "redirect:/index.html";
    }
}