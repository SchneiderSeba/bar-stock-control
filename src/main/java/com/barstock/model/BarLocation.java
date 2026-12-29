package com.barstock.model;

import jakarta.persistence.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.Locale;

@Entity
@Table(name="bar_locations")
public class BarLocation {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY)
    private Long id;
    @Column(nullable=false,length=120) private String name;
    @Column(nullable=false,length=250) private String address;
    @Column(nullable=false) private int orderSequence;
    protected BarLocation() {}
    public BarLocation(String name,String address){rename(name,address);}
    public Long getId(){return id;}
    public String getName(){return name;}
    public String getAddress(){return address;}
    public void rename(String name,String address){this.name=name;this.address=address;}

    // Called only under the location's pessimistic row lock, in the order creation transaction.
    public String reserveOrderNumber(){
        if(id==null||id<1||id>=36L*36*36*36||orderSequence>=999999)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"Se agotó la numeración de pedidos de este local.");
        var code=Long.toString(id,36).toUpperCase(Locale.ROOT);
        String base="PO"+"0".repeat(4-code.length())+code+String.format(Locale.ROOT,"%06d",++orderSequence);
        int check=0;
        for(int i=0;i<base.length();i++)check=(check+Character.digit(base.charAt(i),36)*(i+1))%26;
        return base+(char)('A'+check);
    }
}
