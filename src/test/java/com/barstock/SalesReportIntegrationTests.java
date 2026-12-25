package com.barstock;
import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.http.MediaType;
import com.barstock.repository.StockMovementRepository;
import com.barstock.repository.ProductRepository;
import com.barstock.repository.SalesReportRepository;
import com.barstock.model.StockMovement;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest @AutoConfigureMockMvc @WithMockUser
class SalesReportIntegrationTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired StockMovementRepository movements;
    @Autowired ProductRepository products;
    @Autowired SalesReportRepository reports;
    private long supplier() throws Exception {return json.readTree(mvc.perform(get("/api/suppliers")).andReturn().getResponse().getContentAsString()).get(0).get("id").asLong();}
    private long product(String sku,String unit,Integer ml) throws Exception {
        String body="""
            {"sku":"%s","name":"%s","category":"Sales test","unit":"%s","kegSizeLitres":30,"volumeMl":%s,
             "minimumStock":0,"sellingPrice":100,"active":true,"supplierSkus":[{"supplierId":%d,"sku":"EXT-%s"}]}
            """.formatted(sku,sku,unit,ml,supplier(),sku);
        return json.readTree(mvc.perform(post("/api/products").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
    }
    private void receive(long keg,long bottle,String number) throws Exception {
        mvc.perform(post("/api/invoices").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
            {"invoiceNumber":"%s","supplierId":%d,"items":[{"productId":%d,"quantity":10,"unitCost":50},{"productId":%d,"quantity":10,"unitCost":20}]}
            """.formatted(number,supplier(),keg,bottle))).andExpect(status().isCreated());
    }
    private JsonNode upload(String csv,String period,String date) throws Exception {
        return json.readTree(mvc.perform(multipart("/api/sales-reports").file(new MockMultipartFile("file","ventas.csv","text/csv",csv.getBytes(StandardCharsets.UTF_8)))
            .param("period",period).param("startDate",date).with(csrf())).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }
    private double stock(long id) throws Exception {
        JsonNode all=json.readTree(mvc.perform(get("/api/products")).andReturn().getResponse().getContentAsString());
        for(JsonNode p:all)if(p.get("id").asLong()==id)return p.get("stock").asDouble();throw new AssertionError();
    }
    private byte[] productMixZip() throws Exception {
        ByteArrayOutputStream output=new ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(output)){
            zip.putNextEntry(new ZipEntry("All levels.csv"));
            zip.write(("Type,Menu,\"Item, open item\",Qty sold\n"+
                ",,,99\nmenuItem,FAST BAR,PT Guinness,1\nmenuItem,DRINKS (C&C),PT Guinness,1\n"+
                "menuItem,DRINKS (C&C),Cocktail,2\nmenuItem,MISC.,Service,3\n"+
                "menuItem,FOOD (C&C),Food,4\nmenuItem,LUNCH,Lunch,5\n"+
                "giftCard,Gift card,Gift card,1\n").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("Total sales.csv"));zip.write("Qty sold\n7\n".getBytes(StandardCharsets.UTF_8));zip.closeEntry();
        }
        return output.toByteArray();
    }
    @Test void productMixRequiresExplicitRecipesAndAppliesMultipleIngredientsWithoutCountingSummary() throws Exception {
        long keg=product("MIX-KEG","keg",null),bottle=product("MIX-BOTTLE","bottle",700);
        receive(keg,bottle,"MIX-RECEIVE");
        byte[] zip=productMixZip();
        MockMultipartFile file=new MockMultipartFile("file","ProductMix_2032-01-01_2032-01-31.zip","application/zip",zip);
        JsonNode preview=json.readTree(mvc.perform(multipart("/api/sales-reports/product-mix/preview").file(file).with(csrf()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(3,preview.get("items").size());
        assertEquals("PT Guinness",preview.get("items").get(0).get("itemName").asText());
        assertEquals(2,preview.get("items").get(0).get("sold").asInt());
        assertEquals("Service",preview.get("items").get(2).get("itemName").asText());
        String mappings="""
            [{"itemName":"PT Guinness","ignored":false,"components":[{"productId":%d,"stockUnitsPerSale":0.5}]},
             {"itemName":"Cocktail","ignored":false,"components":[{"productId":%d,"stockUnitsPerSale":0.05},{"productId":%d,"stockUnitsPerSale":0.25}]},
             {"itemName":"Service","ignored":true,"components":[]}]
            """.formatted(keg,keg,bottle);
        mvc.perform(multipart("/api/sales-reports/product-mix").file(file).param("period","MONTHLY")
            .param("startDate","2032-01-04").param("mappings","[]").with(csrf())).andExpect(status().isBadRequest());
        JsonNode report=json.readTree(mvc.perform(multipart("/api/sales-reports/product-mix").file(file).param("period","MONTHLY")
            .param("startDate","2032-01-04").param("mappings",mappings).with(csrf()))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertEquals("READY",report.get("status").asText());
        assertEquals("PRODUCT_MIX",report.get("format").asText());
        assertEquals("2032-01-01",report.get("startDate").asText());
        assertEquals(3,report.get("rowCount").asInt());
        assertEquals(2,report.get("productCount").asInt());
        assertEquals(1.1,report.get("lines").get(0).get("stockDecrease").asDouble(),0.000001);
        assertEquals(0.5,report.get("lines").get(1).get("stockDecrease").asDouble());
        long id=report.get("id").asLong();
        mvc.perform(get("/api/sales-reports/"+id+"/file")).andExpect(status().isOk()).andExpect(content().bytes(zip));
        JsonNode repeat=json.readTree(mvc.perform(multipart("/api/sales-reports/product-mix/preview").file(file).with(csrf()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertTrue(repeat.get("items").get(0).get("recipe").get("components").isArray());
        mvc.perform(post("/api/sales-reports/"+id+"/apply").with(csrf())).andExpect(status().isOk());
        assertEquals(298.9,stock(keg),0.000001);assertEquals(9.5,stock(bottle),0.000001);
        mvc.perform(multipart("/api/sales-reports/product-mix").file(file).param("period","MONTHLY")
            .param("startDate","2032-01-01").param("mappings",mappings).with(csrf())).andExpect(status().isConflict());
    }
    @Test void csvSalesLinkToConfirmedRecipeAndConvertMlToLitresAndBottleFractions() throws Exception {
        long keg=product("RECIPE-KEG","keg",null),bottle=product("RECIPE-BOTTLE","bottle",700);
        receive(keg,bottle,"RECIPE-RECEIVE");
        String recipeBody="""
            {"name":"House Cocktail","ingredients":[{"productId":%d,"amountMl":500},{"productId":%d,"amountMl":35}]}
            """.formatted(keg,bottle);
        long recipeId=json.readTree(mvc.perform(post("/api/recipes").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(recipeBody))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(post("/api/recipes").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
            {"name":"Invalid","ingredients":[{"productId":%d,"amountMl":0}]}
            """.formatted(keg))).andExpect(status().isBadRequest());
        String csv="SKU,nombre del ítem,cantidad vendida,mililitros vendidos\nMENU-HOUSE,House Cocktail,2,0\nRECIPE-KEG,Beer direct,1,1000\n";
        MockMultipartFile file=new MockMultipartFile("file","cocktails.csv","text/csv",csv.getBytes(StandardCharsets.UTF_8));
        long reportsBeforePreview = reports.count();
        long movementsBeforePreview = movements.count();
        JsonNode preview=json.readTree(mvc.perform(multipart("/api/sales-reports/csv/preview").file(file).with(csrf()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertFalse(preview.get("items").get(0).get("matchesProduct").asBoolean());
        assertTrue(preview.get("items").get(0).get("recipeId").isNull());
        assertTrue(preview.get("items").get(1).get("matchesProduct").asBoolean());
        assertEquals(reportsBeforePreview, reports.count());
        assertEquals(movementsBeforePreview, movements.count());
        String links="[{\"sku\":\"MENU-HOUSE\",\"recipeId\":"+recipeId+"},{\"sku\":\"RECIPE-KEG\",\"recipeId\":null}]";
        JsonNode report=json.readTree(mvc.perform(multipart("/api/sales-reports").file(file)
            .param("period","DAILY").param("startDate","2033-02-01").param("recipeLinks",links).with(csrf()))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertEquals("READY",report.get("status").asText());
        assertEquals("CSV_RECIPE",report.get("format").asText());
        assertEquals(2,report.get("lines").get(0).get("stockDecrease").asDouble());
        assertEquals(0.1,report.get("lines").get(1).get("stockDecrease").asDouble(),0.000001);
        assertEquals(2, report.get("lines").size()); // The directly sold keg and recipe keg form one entry.
        assertEquals(keg, report.get("lines").get(0).get("productId").asLong());
        assertEquals(300, stock(keg));
        double snapshot = report.get("lines").get(0).get("revenuePricePerStockUnit").asDouble();
        assertEquals(100.0 / 30, snapshot, 0.0000001);
        var repriced = products.findById(keg).orElseThrow();
        repriced.setSellingPrice(new BigDecimal("180"));
        products.save(repriced);
        JsonNode repeated=json.readTree(mvc.perform(multipart("/api/sales-reports/csv/preview").file(file).with(csrf()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(recipeId,repeated.get("items").get(0).get("recipeId").asLong());
        JsonNode applied = json.readTree(mvc.perform(post("/api/sales-reports/"+report.get("id").asLong()+"/apply").with(csrf()))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(snapshot, applied.get("lines").get(0).get("revenuePricePerStockUnit").asDouble());
        assertEquals(298,stock(keg),0.000001);assertEquals(9.9,stock(bottle),0.000001);
        var sales = movements.findAllByProductIdOrderByCreatedAtDescIdDesc(keg).stream()
            .filter(m -> m.getMovementType() == StockMovement.Type.SALE).toList();
        assertEquals(1, sales.size());
        assertEquals(0, new BigDecimal("-2").compareTo(sales.get(0).getQuantityChange()));
        assertEquals("L", sales.get(0).getQuantityUnit());
        mvc.perform(get("/api/products/{id}/reconciliation", keg)).andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("VERIFIED")).andExpect(jsonPath("$.expectedQuantity").value(298));
    }
    @Test void productMixCanUseSavedMenuRecipe() throws Exception {
        long keg=product("MIX-RECIPE-KEG","keg",null),bottle=product("MIX-RECIPE-BOTTLE","bottle",700);
        receive(keg,bottle,"MIX-RECIPE-RECEIVE");
        long recipeId=json.readTree(mvc.perform(post("/api/recipes").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
            {"name":"ProductMix Cocktail","ingredients":[{"productId":%d,"amountMl":50},{"productId":%d,"amountMl":35}]}
            """.formatted(keg,bottle))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        String mappings="""
            [{"itemName":"PT Guinness","ignored":false,"recipeId":%d,"components":[]},
             {"itemName":"Cocktail","ignored":true,"components":[]},
             {"itemName":"Service","ignored":true,"components":[]}]
            """.formatted(recipeId);
        MockMultipartFile file=new MockMultipartFile("file","ProductMix.zip","application/zip",productMixZip());
        JsonNode report=json.readTree(mvc.perform(multipart("/api/sales-reports/product-mix").file(file)
            .param("period","MONTHLY").param("startDate","2034-01-01").param("mappings",mappings).with(csrf()))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        assertEquals("READY",report.get("status").asText());
        assertEquals(0.1,report.get("lines").get(0).get("stockDecrease").asDouble(),0.000001);
        assertEquals(0.1,report.get("lines").get(1).get("stockDecrease").asDouble(),0.000001);
    }
    @Test void totalsInMillilitresAreGroupedAndAppliedOnceWithHistoryAndOriginalFile() throws Exception {
        long keg=product("SALE-GUINNESS","keg",null),bottle=product("SALE-SPIRIT","bottle",1000);receive(keg,bottle,"SALE-RECEIVE");
        String csv="\uFEFFSKU;nombre del ítem;cantidad vendida;mililitros vendidos\r\nEXT-SALE-GUINNESS;\"Guinness; draught\";5;500\r\nSALE-GUINNESS;Guinness;4;2000\r\nSALE-SPIRIT;Cocktail ingredient;3;300\r\n";
        JsonNode report=upload(csv,"DAILY","2031-07-01");long id=report.get("id").asLong();
        assertEquals("READY",report.get("status").asText());assertEquals(2,report.get("productCount").asInt());
        assertEquals(2.5,report.get("lines").get(0).get("stockDecrease").asDouble());
        assertEquals(3,report.get("lines").get(1).get("stockDecrease").asDouble());assertEquals(300,stock(keg));
        long before=movements.count();
        mvc.perform(post("/api/sales-reports/"+id+"/apply").with(csrf())).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPLIED"));
        assertEquals(297.5,stock(keg));assertEquals(7,stock(bottle));assertEquals(before+2,movements.count());
        mvc.perform(post("/api/sales-reports/"+id+"/apply").with(csrf())).andExpect(status().isConflict());
        mvc.perform(multipart("/api/sales-reports").file(new MockMultipartFile("file","renamed.csv","text/csv",csv.getBytes(StandardCharsets.UTF_8)))
            .param("period","DAILY").param("startDate","2031-07-01").with(csrf())).andExpect(status().isConflict());
        JsonNode overlap=upload(csv,"WEEKLY","2031-06-29");assertEquals("REJECTED",overlap.get("status").asText());
        mvc.perform(get("/api/sales-reports/"+id+"/file")).andExpect(status().isOk()).andExpect(content().bytes(csv.getBytes(StandardCharsets.UTF_8)));
        mvc.perform(get("/api/sales-reports")).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(overlap.get("id").asLong()));
    }
    @Test void unknownSkuOrMalformedCsvRejectsWholeReportAndApplyRechecksStockAtomically() throws Exception {
        long keg=product("SALE-ATOMIC","keg",null),bottle=product("SALE-ATOMIC-B","bottle",700);receive(keg,bottle,"SALE-ATOMIC-RECEIVE");
        String valid="SKU,nombre del ítem,cantidad vendida,mililitros vendidos\nSALE-ATOMIC,Brew,10,1000\nSALE-ATOMIC-B,Spirit,2,50";
        JsonNode invalid=upload(valid+"\nUNKNOWN,Bad,1,10","DAILY","2031-08-01");assertEquals("REJECTED",invalid.get("status").asText());assertEquals(300,stock(keg));
        mvc.perform(post("/api/sales-reports/"+invalid.get("id").asLong()+"/apply").with(csrf())).andExpect(status().isConflict());
        JsonNode malformed=upload("sku,cantidad vendida,mililitros vendidos\n\"unclosed,1,10","MONTHLY","2031-09-18");
        assertEquals("REJECTED",malformed.get("status").asText());assertEquals("2031-09-01",malformed.get("startDate").asText());assertEquals("2031-09-30",malformed.get("endDate").asText());
        JsonNode ready=upload(valid,"DAILY","2031-08-01");assertEquals("READY",ready.get("status").asText());
        assertEquals(2,ready.get("lines").get(1).get("stockDecrease").asDouble());
        mvc.perform(post("/api/products/"+keg+"/adjust").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":-300,\"reason\":\"Test adjustment\"}"))
            .andExpect(status().isOk());
        mvc.perform(post("/api/sales-reports/"+ready.get("id").asLong()+"/apply").with(csrf())).andExpect(status().isBadRequest());
        assertEquals(10,stock(bottle));
        long unconfigured=product("SALE-NO-VOLUME","case",null);
        JsonNode missingVolume=upload("SKU,cantidad vendida,mililitros vendidos\nSALE-NO-VOLUME,1,10","DAILY","2031-10-01");
        assertEquals("REJECTED",missingVolume.get("status").asText());assertTrue(missingVolume.get("errors").get(0).asText().contains("Configura los ml"));
    }

    @Test void simultaneousOverlappingReportsCannotApplyEvenWithDisjointProducts() throws Exception {
        long left = product("RACE-DISJOINT-A", "bottle", 700);
        long right = product("RACE-DISJOINT-B", "bottle", 700);
        receive(left, right, "RACE-DISJOINT-RECEIVE");
        long a = readySale("RACE-DISJOINT-A", 7, "2035-02-01");
        long b = readySale("RACE-DISJOINT-B", 7, "2035-02-01");

        assertEquals(List.of(200, 409), applyConcurrently(a, b));
        assertEquals(13, stock(left) + stock(right));
        assertSingleSale(left, right);
    }

    @Test void simultaneousNonOverlappingReportsRecheckBalanceForSameProduct() throws Exception {
        long shared = product("RACE-SHARED-A", "bottle", 700);
        long other = product("RACE-SHARED-B", "bottle", 700);
        receive(shared, other, "RACE-SHARED-RECEIVE");
        long a = readySale("RACE-SHARED-A", 7, "2035-03-01");
        long b = readySale("RACE-SHARED-A", 7, "2035-03-02");

        assertEquals(List.of(200, 400), applyConcurrently(a, b));
        assertEquals(3, stock(shared));
        assertEquals(10, stock(other));
        assertSingleSale(shared, other);
    }

    private long readySale(String sku, int quantity, String date) throws Exception {
        JsonNode report = upload("sku,cantidad vendida,mililitros vendidos\n" + sku + "," + quantity + ",0", "DAILY", date);
        assertEquals("READY", report.get("status").asText());
        return report.get("id").asLong();
    }

    private List<Integer> applyConcurrently(long a, long b) throws Exception {
        var pool = Executors.newFixedThreadPool(2);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try {
            var first = pool.submit(() -> applyAfterBarrier(a, ready, start));
            var second = pool.submit(() -> applyAfterBarrier(b, ready, start));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            int left = first.get(20, TimeUnit.SECONDS), right = second.get(20, TimeUnit.SECONDS);
            return List.of(Math.min(left, right), Math.max(left, right));
        } finally {
            start.countDown();
            pool.shutdownNow();
        }
    }

    private int applyAfterBarrier(long id, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Race did not start");
        return mvc.perform(post("/api/sales-reports/" + id + "/apply").with(user("sales-race")).with(csrf()))
            .andReturn().getResponse().getStatus();
    }

    private void assertSingleSale(long first, long second) {
        long count = 0;
        for (long productId : List.of(first, second))
            count += movements.findAllByProductIdOrderByCreatedAtDescIdDesc(productId).stream()
                .filter(movement -> movement.getMovementType() == StockMovement.Type.SALE).count();
        assertEquals(1, count);
    }
}
