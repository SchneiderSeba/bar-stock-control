package com.barstock.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import static org.junit.jupiter.api.Assertions.*;

class MaintenanceConfigurationTests {
    @Test void maintenanceBlocksAllBusinessRequestsBeforeSecurityOrDatabase() throws Exception {
        var gate=new MaintenanceConfiguration.MaintenanceFilter(true);
        for(String path : new String[]{"/","/api/auth/csrf","/api/auth/login","/api/products","/api/admin/test-data","/api/purchase-orders/id/send"}){
            for(String method:new String[]{"GET","POST","DELETE"}){
                var req=new MockHttpServletRequest(method,path);
                var res=new MockHttpServletResponse();
                var chain=new MockFilterChain();
                gate.doFilter(req,res,chain);
                assertEquals(503,res.getStatus(),method+" "+path);
                assertEquals("no-store",res.getHeader("Cache-Control"));
                assertNull(chain.getRequest());
            }
        }
    }
    @Test void healthAndNormalTrafficPass() throws Exception {
        var health=new MockFilterChain();
        new MaintenanceConfiguration.MaintenanceFilter(true).doFilter(new MockHttpServletRequest("GET","/api/health"),new MockHttpServletResponse(),health);
        assertNotNull(health.getRequest());
        var regular=new MockFilterChain();
        new MaintenanceConfiguration.MaintenanceFilter(false).doFilter(new MockHttpServletRequest("POST","/api/products"),new MockHttpServletResponse(),regular);
        assertNotNull(regular.getRequest());
    }
}
