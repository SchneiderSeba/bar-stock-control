package com.barstock.model;

import jakarta.persistence.*;
import java.time.Instant;
import com.barstock.model.PurchaseOrder.DeliveryStatus;

/** Durable claim, immutable destination/subject; uncertain attempts never automatically retry. */
@Entity
@Table(name="manager_note_mail_deliveries",
    uniqueConstraints=@UniqueConstraint(name="manager_note_mail_recipient_uq",columnNames={"document_id","recipient"}))
public class ManagerNoteMailDelivery {
    public enum Status { READY, SENDING, SENT, UNCERTAIN }
    @Id @Column(length=36) private String id;
    @Column(nullable=false) private Long documentId;
    @Column(nullable=false,length=180) private String recipient;
    @Column(nullable=false,length=240) private String subject;
    @Enumerated(EnumType.STRING) @Column(nullable=false,length=16) private Status status;
    @Column(nullable=false) private Instant createdAt;
    private Instant sendStartedAt;
    private Instant sentAt;
    @Column(length=180) private String sentBy;
    @Column(length=40) private String sendErrorCode;
    @Column(length=36,unique=true) private String providerMessageId;
    @Enumerated(EnumType.STRING) @Column(length=16) private DeliveryStatus deliveryStatus;
    private Instant deliveryAttemptedAt;
    private Instant deliveryCheckedAt;
    @Column(length=40) private String deliveryErrorCode;
    private Instant deliveryReconciledAt;
    @Column(length=180) private String deliveryReconciledBy;
    protected ManagerNoteMailDelivery(){}
    public ManagerNoteMailDelivery(String id,Long documentId,String recipient,String subject,Instant now){
        this.id=id;this.documentId=documentId;this.recipient=recipient;this.subject=subject;
        this.createdAt=now;this.status=Status.READY;
    }
    public String getId(){return id;}
    public Long getDocumentId(){return documentId;}
    public String getRecipient(){return recipient;}
    public String getSubject(){return subject;}
    public Status getStatus(){return status;}
    public Instant getCreatedAt(){return createdAt;}
    public Instant getSendStartedAt(){return sendStartedAt;}
    public Instant getSentAt(){return sentAt;}
    public String getSentBy(){return sentBy;}
    public String getSendErrorCode(){return sendErrorCode;}
    public String getProviderMessageId(){return providerMessageId;}
    public DeliveryStatus getDeliveryStatus(){return deliveryStatus;}
    public Instant getDeliveryAttemptedAt(){return deliveryAttemptedAt;}
    public Instant getDeliveryCheckedAt(){return deliveryCheckedAt;}
    public String getDeliveryErrorCode(){return deliveryErrorCode;}
    public void beginSend(String actor,Instant now){
        if(status!=Status.READY)throw new IllegalStateException("Send already claimed");
        status=Status.SENDING;sentBy=actor;sendStartedAt=now;sendErrorCode=null;
    }
    public void finishSend(String receipt,Instant now,String code,boolean definitelyNotAttempted){
        if(status!=Status.SENDING)throw new IllegalStateException("No outstanding send");
        sendErrorCode=code;
        if(definitelyNotAttempted){status=Status.READY;return;}
        if(receipt==null){status=Status.UNCERTAIN;return;}
        status=Status.SENT;providerMessageId=receipt;sentAt=now;deliveryStatus=DeliveryStatus.ACCEPTED;
    }
    public void beginLookup(Instant when){deliveryAttemptedAt=when;deliveryErrorCode=null;}
    public void lookupFailed(String code){deliveryErrorCode=code;}
    public void observeDelivery(String receipt,DeliveryStatus observed,Instant now,String actor){
        if(providerMessageId==null){
            providerMessageId=receipt;deliveryReconciledAt=now;deliveryReconciledBy=actor;status=Status.SENT;sentAt=now;
        }else if(!providerMessageId.equals(receipt)){throw new IllegalStateException("Receipt changed");}
        // A tracking event or unknown state must not overwrite independently verified delivery.
        if(deliveryStatus==null||deliveryStatus==DeliveryStatus.ACCEPTED||deliveryStatus==DeliveryStatus.DELAYED||
            deliveryStatus==DeliveryStatus.UNKNOWN||deliveryStatus==DeliveryStatus.ACTIVITY||
            (observed!=DeliveryStatus.ACCEPTED&&observed!=DeliveryStatus.DELAYED&&observed!=DeliveryStatus.UNKNOWN&&observed!=DeliveryStatus.ACTIVITY))
            deliveryStatus=observed;
        deliveryCheckedAt=now;deliveryErrorCode=null;
    }
}
