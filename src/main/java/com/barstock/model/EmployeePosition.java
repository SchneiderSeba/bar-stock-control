package com.barstock.model;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/** Business position catalog; position names carry no authorization or tip-allocation meaning. */
public enum EmployeePosition {
    BARTENDER("Bartender"), WAITER("Waiter"), CLEANER("Cleaner"), COMMI_CHEF("Commi Chef"),
    SUB_CHEF("Sub Chef"), KITCHEN_PORTER("Kitchen Porter"), BAR_MANAGER("Bar Manager"),
    FOH_SUPERVISOR("FOH Supervisor"), BAR_SUPERVISOR("Bar Supervisor"),
    GENERAL_MANAGER("General Manager"), PUB_MANAGER("Pub Manager");

    private final String label;
    EmployeePosition(String label){this.label=label;}
    public String label(){return label;}
    public static List<String> labels(){return Arrays.stream(values()).map(EmployeePosition::label).toList();}
    public static Optional<EmployeePosition> fromLabel(String label){return Arrays.stream(values()).filter(p->p.label.equals(label)).findFirst();}
}
