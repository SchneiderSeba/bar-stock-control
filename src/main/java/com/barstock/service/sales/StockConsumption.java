package com.barstock.service.sales;

import com.barstock.model.Product;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.*;

import static com.barstock.service.sales.SalesFileSupport.bad;

public final class StockConsumption {
    private StockConsumption() {}

    public record Line(Long productId, String productName, String sku, BigDecimal sold, BigDecimal soldMl,
                       BigDecimal stockDecrease, String stockUnit, Integer volumeMl, BigDecimal revenuePricePerStockUnit,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Integer recipeUnitVolumeMl) {
        Line withDecrease(BigDecimal decrease, int volume) {
            return new Line(productId, productName, sku, sold, soldMl, decrease, stockUnit, volume, revenuePricePerStockUnit, recipeUnitVolumeMl);
        }

        Line withPrice(BigDecimal price) {
            return new Line(productId, productName, sku, sold, soldMl, stockDecrease, stockUnit, volumeMl, price, recipeUnitVolumeMl);
        }
    }

    record Consumption(Product product, String sku, BigDecimal sold, BigDecimal soldMl, BigDecimal stockUnits,
                       Integer recipeUnitVolumeMl) {}

    private static final BigDecimal MLS_PER_LITRE = BigDecimal.valueOf(1000);

    static Consumption direct(Product product, DirectCsvReader.Item item) {
        if (item.soldMl() == null) throw bad("mililitros fuera de rango");
        boolean bottle = "bottle".equalsIgnoreCase(product.getUnit());
        return new Consumption(product, item.sku(), item.sold(), item.soldMl(),
            bottle ? item.sold() : stockUnits(product, item.soldMl()), null);
    }

    static Consumption mapped(Product product, BigDecimal sold, BigDecimal stockUnitsPerSale) {
        BigDecimal units = sold.multiply(stockUnitsPerSale);
        BigDecimal ml = "bottle".equalsIgnoreCase(product.getUnit()) ? BigDecimal.ZERO : units.multiply(BigDecimal.valueOf(stockMeasure(product)));
        return new Consumption(product, product.getSku(), sold, ml, units, null);
    }

    static Consumption ingredient(Product product, BigDecimal sold, BigDecimal amountMl) {
        BigDecimal ml = sold.multiply(amountMl);
        return new Consumption(product, product.getSku(), sold, ml, stockUnits(product, ml), recipeUnitVolume(product));
    }

    public static int recipeUnitVolume(Product product) {
        if (product == null || !product.isActive()) throw bad("Producto inexistente o inactivo en receta");
        if (litres(product)) return MLS_PER_LITRE.intValueExact();
        if ("ml".equalsIgnoreCase(product.getUnit())) return 1;
        if (product.getVolumeMl() == null || product.getVolumeMl() <= 0)
            throw bad("Configura los ml por unidad de " + product.getName() + " en Productos");
        return product.getVolumeMl();
    }

    static int stockMeasure(Product product) {
        // Keep the historical CSV bottle contract: direct bottle sales already express stock units.
        return "bottle".equalsIgnoreCase(product.getUnit()) ? 1 : recipeUnitVolume(product);
    }

    static boolean litres(Product product) {
        return "keg".equals(product.getUnit()) || "L".equalsIgnoreCase(product.getUnit());
    }

    static String unit(Product product) {
        return "keg".equals(product.getUnit()) ? "L" : product.getUnit();
    }

    static BigDecimal price(Product product) {
        BigDecimal selling = product.getSellingPrice();
        if (selling == null || selling.signum() < 0) throw bad("Precio de venta inválido: " + product.getName());
        if (!"keg".equals(product.getUnit())) return selling;
        if (product.getKegSizeLitres() == null || product.getKegSizeLitres() <= 0)
            throw bad("Configura los litros del barril de " + product.getName());
        return selling.divide(BigDecimal.valueOf(product.getKegSizeLitres()), MathContext.DECIMAL64);
    }

    static BigDecimal quantity(BigDecimal value) {
        return value.setScale(6, RoundingMode.HALF_UP);
    }

    private static BigDecimal stockUnits(Product product, BigDecimal ml) {
        return ml.divide(BigDecimal.valueOf(recipeUnitVolume(product)), MathContext.DECIMAL128);
    }

    static final class Total {
        private final Product product;
        private final Set<String> skus = new LinkedHashSet<>();
        private BigDecimal sold = BigDecimal.ZERO;
        private BigDecimal ml = BigDecimal.ZERO;
        private BigDecimal units = BigDecimal.ZERO;
        private Integer recipeVolume;

        Total(Product product) { this.product = product; }

        void add(Consumption input) {
            skus.add(input.sku());
            sold = sold.add(input.sold());
            ml = ml.add(input.soldMl());
            units = units.add(input.stockUnits());
            if (input.recipeUnitVolumeMl() != null) recipeVolume = input.recipeUnitVolumeMl();
        }

        Line line() {
            BigDecimal decrease = quantity(units);
            if (decrease.precision() - decrease.scale() > 12) throw bad("Cantidad demasiado grande para " + product.getName());
            if (decrease.signum() == 0) return null;
            return new Line(product.getId(), product.getName(), String.join(" / ", skus), sold, ml, decrease,
                unit(product), stockMeasure(product), price(product), recipeVolume);
        }
    }
}
