package com.dellivery.ndrrescue.controller;

import com.dellivery.ndrrescue.service.CustomerChatService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/api/customer/chat")
public class CustomerChatController {
    private final CustomerChatService chat;
    public CustomerChatController(CustomerChatService chat){this.chat=chat;}

    @GetMapping
    public ResponseEntity<Map<String,Object>> get(@RequestHeader(value="X-Chat-Token",required=false) String token) {
        return ResponseEntity.ok().header("Cache-Control","no-store").body(chat.get(token));
    }

    public record CustomerRequest(String text){
        @Override public String toString(){return "CustomerRequest[REDACTED]";}
    }

    @PostMapping("/messages")
    public ResponseEntity<Map<String,Object>> send(@RequestHeader(value="X-Chat-Token",required=false) String token,
                                                    @RequestBody CustomerRequest body) {
        return ResponseEntity.ok().header("Cache-Control","no-store").body(chat.send(token,body.text()));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String,String>> status(ResponseStatusException ex){
        return ResponseEntity.status(ex.getStatusCode()).header("Cache-Control","no-store")
                .body(Map.of("error",ex.getReason()==null?"Request rejected":ex.getReason()));
    }
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String,String>> unavailable(){
        return ResponseEntity.status(503).header("Cache-Control","no-store")
                .body(Map.of("error","Chat temporarily unavailable"));
    }
}