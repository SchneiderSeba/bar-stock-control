package com.barstock.service;

import com.barstock.api.ApiController.ProductInput;
import com.barstock.api.ApiController.SupplierSkuInput;
import com.barstock.model.Product;
import com.barstock.model.ProductSupplierSku;
import com.barstock.repository.ProductSupplierSkuRepository;
import com.barstock.repository.SupplierRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

@Service
public class ProductCatalog {
    private final SupplierRepository suppliers;
    private final ProductSupplierSkuRepository supplierSkus;

    public ProductCatalog(SupplierRepository suppliers, ProductSupplierSkuRepository supplierSkus) {
        this.suppliers = suppliers;
        this.supplierSkus = supplierSkus;
    }

    /** Configures a product and its supplier codes inside the caller's transaction. */
    public Product configure(Product product, ProductInput input) {
        boolean creating = product.getId() == null;
        if (!creating && !Objects.equals(product.getUnit(), input.unit())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "La unidad de medida solo se puede asignar al crear el producto. Para otro formato, crea un producto nuevo.");
        }
        boolean keg = "keg".equalsIgnoreCase(input.unit().trim());
        if (keg && (input.kegSizeLitres() == null || !List.of(20, 30, 50).contains(input.kegSizeLitres()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Selecciona un keg de 50 L, 30 L o 20 L");
        }
        product.setSku(input.sku());
        product.setName(input.name());
        product.setCategory(input.category());
        if (creating) product.setUnit(keg ? "keg" : input.unit());
        product.setKegSizeLitres(keg ? input.kegSizeLitres() : null);
        product.setVolumeMl(input.volumeMl());
        if (creating) product.recordStockOpening();
        product.setMinimumStock(input.minimumStock());
        product.setSellingPrice(input.sellingPrice());
        product.setActive(input.active());
        if (input.supplierSkus() != null) {
            replaceSupplierCodes(product, input.supplierSkus());
        } else if (input.supplierId() != null) {
            product.setSupplier(suppliers.findById(input.supplierId()).orElseThrow(ProductCatalog::supplierNotFound));
        }
        return product;
    }

    private void replaceSupplierCodes(Product product, List<SupplierSkuInput> links) {
        Set<String> seen = new HashSet<>();
        List<ProductSupplierSku> entries = new ArrayList<>();
        long productId = product.getId() == null ? -1L : product.getId();
        for (SupplierSkuInput link : links) {
            String code = link.sku().trim();
            if (!seen.add(link.supplierId() + ":" + code)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Proveedor y SKU repetidos");
            }
            if (supplierSkus.existsBySupplierIdAndSkuAndProductIdNot(link.supplierId(), code, productId)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Ese SKU del proveedor ya pertenece a otro producto");
            }
            var entry = product.getSupplierSkus().stream()
                    .filter(old -> old.getId() != null && old.getSupplier().getId().equals(link.supplierId()) && old.getSku().equals(code))
                    .findFirst().orElseGet(ProductSupplierSku::new);
            entry.setSupplier(suppliers.findById(link.supplierId()).orElseThrow(ProductCatalog::supplierNotFound));
            entry.setSku(code);
            entries.add(entry);
        }
        product.replaceSupplierSkus(entries);
        product.setSupplier(null);
    }

    private static ResponseStatusException supplierNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Supplier not found");
    }
}
