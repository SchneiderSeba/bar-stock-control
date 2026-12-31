package com.barstock.managersnotes.toast;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/** Dedicated key (32 bytes, base64). AAD binds ciphertext to tenant, local and provider restaurant. */
@Component
final class ToastSecretBox {
    private final SecretKeySpec key;
    private final SecureRandom rng=new SecureRandom();
    private final ObjectMapper json;
    record Credentials(String clientId,String clientSecret) {
        @Override public String toString(){return "[redacted]";}
    }
    ToastSecretBox(ObjectMapper json,@Value("${BARSTOCK_TOAST_SECRET_KEY:}") String configured){
        this.json=json;
        SecretKeySpec candidate=null;
        try{
            byte[] raw=Base64.getDecoder().decode(configured);
            if(raw.length==32)candidate=new SecretKeySpec(raw,"AES");
            java.util.Arrays.fill(raw,(byte)0);
        }catch(IllegalArgumentException ignored){}
        key=candidate;
    }
    boolean available(){return key!=null;}
    String encrypt(Credentials c,long company,long location,String restaurant){
        if(!available())throw new ToastSalesCalculator.Hold("Falta la clave de cifrado Toast del servidor.");
        try{
            byte[] nonce=new byte[12];rng.nextBytes(nonce);
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,key,new GCMParameterSpec(128,nonce));
            cipher.updateAAD(aad(company,location,restaurant));
            byte[] data=json.writeValueAsBytes(c);
            try{
                byte[] encrypted=cipher.doFinal(data);
                return Base64.getEncoder().encodeToString(ByteBuffer.allocate(nonce.length+encrypted.length).put(nonce).put(encrypted).array());
            }finally{java.util.Arrays.fill(data,(byte)0);}
        }catch(Exception e){throw new ToastSalesCalculator.Hold("No se pudo cifrar la conexión Toast.");}
    }
    Credentials decrypt(String value,long company,long location,String restaurant){
        if(!available())throw new ToastSalesCalculator.Hold("Falta la clave de cifrado Toast del servidor.");
        try{
            byte[] packed=Base64.getDecoder().decode(value);
            if(packed.length<28)throw new IllegalArgumentException();
            byte[] nonce=java.util.Arrays.copyOfRange(packed,0,12),data=java.util.Arrays.copyOfRange(packed,12,packed.length);
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,nonce));
            cipher.updateAAD(aad(company,location,restaurant));
            byte[] clear=cipher.doFinal(data);
            try{return json.readValue(clear,Credentials.class);}finally{java.util.Arrays.fill(clear,(byte)0);}
        }catch(Exception e){throw new ToastSalesCalculator.Hold("No se pudo descifrar la conexión Toast; revisar configuración.");}
    }
    private static byte[] aad(long company,long location,String restaurant){
        return ("barstock-toast-v1:"+company+":"+location+":"+restaurant).getBytes(StandardCharsets.UTF_8);
    }
}
