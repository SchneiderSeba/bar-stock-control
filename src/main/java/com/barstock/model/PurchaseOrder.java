package com.barstock.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name="purchase_orders")
public class PurchaseOrder {
    public enum Status { DRAFT, SENDING, SENT, UNCERTAIN }
    public enum DeliveryStatus { ACCEPTED, DELIVERED, BOUNCED, DELAYED, FAILED, SUPPRESSED, COMPLAINED, ACTIVITY, UNKNOWN }
    @Id @Column(length=36) private String id;
    @Column(nullable=false,length=64) private String requestHash;
    @Column(nullable=false,length=180) private String createdBy;
    @Column(nullable=false) private Instant createdAt;
    @Column(nullable=false,length=1048576) private String snapshot;
    @Column(nullable=false,length=1048576) private String html;
    @Column(nullable=false,length=1048576) private String csv;
    @Column(nullable=false,length=2097152) private String pdf;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=16) private Status status;
    @Column(length=40) private String sendErrorCode;
    private Instant sendStartedAt;
    private Instant sentAt;
    @Column(length=180) private String sentBy;
    @Column(length=36,unique=true) private String providerMessageId;
    @Enumerated(EnumType.STRING) @Column(length=16) private DeliveryStatus deliveryStatus;
    private Instant deliveryAttemptedAt;
    private Instant deliveryCheckedAt;
    @Column(length=40) private String deliveryErrorCode;
    private Instant deliveryReconciledAt;
    @Column(length=180) private String deliveryReconciledBy;
    protected PurchaseOrder() {}
    public PurchaseOrder(String id, String hash, String actor, Instant now, String snapshot, String html, String csv, String pdf) {
        this.id=id; requestHash=hash; createdBy=actor; createdAt=now; this.snapshot=snapshot;this.html=html;this.csv=csv;this.pdf=pdf;status=Status.DRAFT;
    }
    public String getId(){return id;}
    public String getRequestHash(){return requestHash;}
    public String getCreatedBy(){return createdBy;}
    public Instant getCreatedAt(){return createdAt;}
    public String getSnapshot(){return snapshot;}
    public String getHtml(){return html;}
    public String getCsv(){return csv;}
    public String getPdf(){return pdf;}
    public Status getStatus(){return status;}
    public Instant getSendStartedAt(){return sendStartedAt;}
    public Instant getSentAt(){return sentAt;}
    public String getSentBy(){return sentBy;}
    public String getSendErrorCode(){return sendErrorCode;}
    public void beginSend(String actor,Instant now){if(status!=Status.DRAFT)throw new IllegalStateException();status=Status.SENDING;sendErrorCode=null;sentBy=actor;sendStartedAt=now;}
    public String getProviderMessageId(){return providerMessageId;}
    public DeliveryStatus getDeliveryStatus(){return deliveryStatus;}
    public Instant getDeliveryAttemptedAt(){return deliveryAttemptedAt;}
    public Instant getDeliveryCheckedAt(){return deliveryCheckedAt;}
    public String getDeliveryErrorCode(){return deliveryErrorCode;}
    public Instant getDeliveryReconciledAt(){return deliveryReconciledAt;}
    public String getDeliveryReconciledBy(){return deliveryReconciledBy;}
    public void finishSend(String receipt,Instant now,String code){
        if(status!=Status.SENDING)throw new IllegalStateException();
        status=receipt!=null?Status.SENT:Status.UNCERTAIN;sendErrorCode=code;
        if(receipt!=null){providerMessageId=receipt;deliveryStatus=DeliveryStatus.ACCEPTED;sentAt=now;}
    }
    public void beginDeliveryCheck(Instant now){deliveryAttemptedAt=now;deliveryErrorCode=null;}
    public void deliveryCheckFailed(String code){deliveryErrorCode=code;}
    public void observeDelivery(String receipt,DeliveryStatus observed,Instant now,String actor){
        if(providerMessageId==null){
            // A verified immutable recipient/subject match is required by the service before attaching.
            providerMessageId=receipt;deliveryReconciledAt=now;deliveryReconciledBy=actor;
            if(status!=Status.SENT){status=Status.SENT;sentAt=now;}
        }else if(!providerMessageId.equals(receipt))throw new IllegalStateException("Receipt changed");
        // Resend's last_event can be tracking activity or unknown, not a delivery outcome.
        if(deliveryStatus==null||deliveryStatus==DeliveryStatus.ACCEPTED||deliveryStatus==DeliveryStatus.DELAYED||
           deliveryStatus==DeliveryStatus.UNKNOWN||deliveryStatus==DeliveryStatus.ACTIVITY||
           (observed!=DeliveryStatus.ACCEPTED&&observed!=DeliveryStatus.DELAYED&&observed!=DeliveryStatus.UNKNOWN&&observed!=DeliveryStatus.ACTIVITY))
            deliveryStatus=observed;
        deliveryCheckedAt=now;deliveryErrorCode=null;
    }
    public void rejectBeforeSend(String code){if(status!=Status.SENDING)throw new IllegalStateException();status=Status.DRAFT;sendErrorCode=code;}
}
