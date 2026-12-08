package com.intera.adegaunderground.dto;

import com.intera.adegaunderground.entity.Produto;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/** Custo unitário do produto: exposição no StockProductDTO e "ausente x null" no corpo do POST/PUT. */
class ProductCostTest {

    private static final String BASE = "{\"nome\":\"Heineken\",\"preco\":12.50,\"embalagem\":\"GARRAFA\","
            + "\"volumeMl\":600,\"qtdMinima\":2,\"qtdUnidade\":10,\"categoria\":\"BEBIDA_UNIDADE\"";

    private static ProdutoRequestDTO read(String extra) {
        return JsonMapper.builder().build().readValue(BASE + extra + "}", ProdutoRequestDTO.class);
    }

    @Test
    void absentNullAndNumberAreDistinguished() {
        assertNull(read("").custoUnitario());                                                        // ausente: mantém
        assertEquals(new DecimalInformado(null), read(",\"custoUnitario\":null").custoUnitario());   // null: limpa
        assertEquals(new BigDecimal("7.35"), read(",\"custoUnitario\":7.35").custoUnitario().valor());
        assertEquals(new BigDecimal("2.5"), read(",\"custoUnitario\":\"2.5\"").custoUnitario().valor());
    }

    @Test
    void costFollowsThePriceValidation() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        assertTrue(validator.validate(read(",\"custoUnitario\":0")).isEmpty());
        assertTrue(validator.validate(read(",\"custoUnitario\":99999999.99")).isEmpty());
        assertTrue(validator.validate(read(",\"custoUnitario\":null")).isEmpty());
        assertTrue(validator.validate(read("")).isEmpty());
        for (String bad : new String[]{"-0.01", "1.234", "123456789.00"}) {
            var violations = validator.validate(read(",\"custoUnitario\":" + bad));
            assertEquals(1, violations.size(), bad);
            assertEquals("custoUnitario.valor", violations.iterator().next().getPropertyPath().toString());
        }
    }

    @Test
    void stockProductExposesTheUnitCostAndKeepsTheLegacyPurchaseValue() {
        Produto p = new Produto();
        p.setIdProduto(1);
        p.setValorCompra(7);
        assertNull(StockProductDTO.from(p).custoUnitario());
        assertEquals(7, StockProductDTO.from(p).valorCompra());

        p.setCustoUnitario(new BigDecimal("7.35"));
        assertEquals(new BigDecimal("7.35"), StockProductDTO.from(p).custoUnitario());
    }
}
