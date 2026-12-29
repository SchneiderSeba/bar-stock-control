package com.barstock.repository;

import com.barstock.api.InventoryViews.*;
import com.barstock.model.Product;
import com.barstock.model.SupplierInvoice;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Scalar reads: never hydrate Product, its image bytes or its EAGER associations in a list. */
public interface InventoryReadRepository extends Repository<Product, Long> {

    /** Full scalar list only for screens that need all rows (charts/recipe selectors). */
    @Query("""
        select new com.barstock.api.InventoryViews$ProductSummary(p.id, p.sku, p.name, p.category, p.unit,
            p.kegSizeLitres, p.volumeMl, p.stock, p.minimumStock, p.costPrice, p.sellingPrice, p.active, p.imageVersion)
        from Product p order by p.name, p.id
        """)
    List<ProductSummary> productAll();

    @Query("""
        select new com.barstock.api.InventoryViews$ProductSummary(p.id, p.sku, p.name, p.category, p.unit,
            p.kegSizeLitres, p.volumeMl, p.stock, p.minimumStock, p.costPrice, p.sellingPrice, p.active, p.imageVersion)
        from Product p left join p.supplier legacy
        where :q = ''
          or locate(:q, lower(concat(p.name, ' ', p.sku, ' ', p.category))) > 0
          or exists (select 1 from ProductSupplierSku link
                       where link.product = p and (locate(:q, lower(link.sku)) > 0 or locate(:q, lower(link.supplier.name)) > 0))
          or (legacy.id is not null and locate(:q, lower(legacy.name)) > 0
              and not exists (select 1 from ProductSupplierSku link where link.product = p))
        order by p.name, p.id
        """)
    Slice<ProductSummary> productPage(@Param("q") String query, Pageable page);

    @Query("""
        select new com.barstock.api.InventoryViews$InvoiceHeader(i.id, i.invoiceNumber, i.supplier.name, i.invoiceDate,
            i.status, i.total, (select count(line.id) from SupplierInvoiceItem line where line.invoice = i),
            p.paymentDate, p.recordedAt, p.recordedBy, p.reference)
        from SupplierInvoice i left join InvoicePayment p on p.invoice.id = i.id
        where (:supplierId = 0 or i.supplier.id = :supplierId)
          and (:allStatuses = true or i.status = :status)
          and (:q = '' or locate(:q, lower(i.invoiceNumber)) > 0)
          and i.invoiceDate between :fromDate and :toDate
        order by i.invoiceDate desc, i.id desc
        """)
    Slice<InvoiceHeader> invoicePage(@Param("supplierId") long supplierId, @Param("allStatuses") boolean allStatuses,
                                     @Param("status") SupplierInvoice.Status status, @Param("q") String query,
                                     @Param("fromDate") LocalDate from, @Param("toDate") LocalDate to, Pageable page);

    @Query("""
        select new com.barstock.api.InventoryViews$InvoiceLine(l.id, l.product.id, l.product.name, l.product.sku,
            l.product.unit, l.product.kegSizeLitres, l.supplierSku, l.quantity, l.unitCost, l.lineTotal)
        from SupplierInvoiceItem l where l.invoice.id = :id
        order by l.id
        """)
    List<InvoiceLine> invoiceLines(@Param("id") Long id);

    @Query("""
        select new com.barstock.api.InventoryViews$Purchase(l.id, l.invoice.id, l.invoice.invoiceNumber,
            l.invoice.invoiceDate, l.invoice.supplier.id, l.invoice.supplier.name, l.supplierSku, l.quantity, l.unitCost, l.lineTotal)
        from SupplierInvoiceItem l where l.product.id = :id
        order by l.invoice.invoiceDate desc, l.invoice.id desc, l.id
        """)
    List<Purchase> productPurchases(@Param("id") Long id);

    @Query("""
        select new com.barstock.api.InventoryViews$InvoiceOption(p.id, p.sku, p.name, p.unit, p.kegSizeLitres, link.sku)
        from ProductSupplierSku link join link.product p where link.supplier.id = :id
        order by p.name, p.id, link.id
        """)
    List<InvoiceOption> invoiceOptions(@Param("id") Long supplierId);

    @Query("""
        select new com.barstock.api.InventoryViews$InvoiceOption(p.id, p.sku, p.name, p.unit, p.kegSizeLitres, p.sku)
        from Product p where p.supplier.id = :id
          and not exists (select 1 from ProductSupplierSku link where link.product = p)
        order by p.name, p.id
        """)
    List<InvoiceOption> legacyInvoiceOptions(@Param("id") Long supplierId);
    @Query("""
        select new com.barstock.api.InventoryViews$InvoiceOption(p.id, p.sku, p.name, p.unit, p.kegSizeLitres, link.sku)
        from ProductSupplierSku link join link.product p where link.supplier.id = :id and p.active = true
        order by p.name, p.id, link.id
        """)
    List<InvoiceOption> activeOrderOptions(@Param("id") Long supplierId);

    @Query("""
        select new com.barstock.api.InventoryViews$InvoiceOption(p.id, p.sku, p.name, p.unit, p.kegSizeLitres, p.sku)
        from Product p where p.supplier.id = :id and p.active = true
          and not exists (select 1 from ProductSupplierSku link where link.product = p)
        order by p.name, p.id
        """)
    List<InvoiceOption> activeLegacyOrderOptions(@Param("id") Long supplierId);
}
