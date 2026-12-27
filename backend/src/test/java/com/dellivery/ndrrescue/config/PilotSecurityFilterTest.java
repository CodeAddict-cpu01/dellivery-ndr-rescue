package com.dellivery.ndrrescue.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import jakarta.servlet.FilterChain;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PilotSecurityFilterTest {
    @Test void ordinaryTestRoutesAreBlockedWhenDisabled() throws Exception {
        var request=new MockHttpServletRequest("POST","/api/test/conversations/start/1");
        var response=new MockHttpServletResponse();
        FilterChain chain=mock(FilterChain.class);
        new PilotSecurityFilter(false).doFilter(request,response,chain);
        assertEquals(404,response.getStatus());
        verifyNoInteractions(chain);
    }
    @Test void evaluatorRoutesAreNotBlockedByLocalTestFlag() throws Exception {
        var request=new MockHttpServletRequest("POST","/api/eval/conversations");
        var response=new MockHttpServletResponse();
        FilterChain chain=mock(FilterChain.class);
        new PilotSecurityFilter(false).doFilter(request,response,chain);
        verify(chain).doFilter(request,response);
        assertEquals("no-store",response.getHeader("Cache-Control"));
        assertEquals("no-referrer",response.getHeader("Referrer-Policy"));
    }
    @Test void localTestRoutesRemainAvailableWhenExplicitlyEnabled() throws Exception {
        var request=new MockHttpServletRequest("GET","/api/test/tms/connection");
        var response=new MockHttpServletResponse();
        FilterChain chain=mock(FilterChain.class);
        new PilotSecurityFilter(true).doFilter(request,response,chain);
        verify(chain).doFilter(request,response);
    }
}