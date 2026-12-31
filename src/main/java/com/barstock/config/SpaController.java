package com.barstock.config;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
public class SpaController {
    @RequestMapping(value = {"/", "/stock", "/products", "/products/{id}", "/suppliers", "/purchase-orders", "/locations", "/invoices", "/sales-reports", "/recipes", "/users", "/test-data", "/login", "/register", "/general", "/general/shifts", "/general/employees", "/general/employees/{id}", "/general/cash-tips", "/general/managers-notes", "/employee"})
    public String forward() { return "forward:/index.html"; }
}
