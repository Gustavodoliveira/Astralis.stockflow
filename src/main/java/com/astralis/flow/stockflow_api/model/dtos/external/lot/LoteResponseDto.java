package com.astralis.flow.stockflow_api.model.dtos.external.lot;

public record LoteResponseDto(
    Long id,
    String identificacao,
    Long produtoId,
    String identificacaoProduto,
    String descricao,
    String dataCriacao,
    Integer quantidade,
    Integer saldo,
    String dataValidade,
    String localizacao,
    String depositoDescricao, Long depositoId, Long reservado, Long disponivel) {
  public LoteResponseDto(Long id,String identificacao,Long produtoId,String identificacaoProduto,String descricao,
      String dataCriacao,Integer quantidade,Integer saldo,String dataValidade,String localizacao,String depositoDescricao,Long depositoId) {
    this(id,identificacao,produtoId,identificacaoProduto,descricao,dataCriacao,quantidade,saldo,dataValidade,localizacao,depositoDescricao,depositoId,0L,Math.max(0L,saldo==null?0L:saldo.longValue()));
  }
  public LoteResponseDto(Long id,String identificacao,Long produtoId,String identificacaoProduto,String descricao,
      String dataCriacao,Integer quantidade,Integer saldo,String dataValidade,String localizacao,String depositoDescricao) {
    this(id,identificacao,produtoId,identificacaoProduto,descricao,dataCriacao,quantidade,saldo,dataValidade,localizacao,depositoDescricao,null);
  }
  public LoteResponseDto withAvailability(long reserved) {
    long active=Math.max(0L,reserved);
    return new LoteResponseDto(id,identificacao,produtoId,identificacaoProduto,descricao,dataCriacao,quantidade,saldo,
        dataValidade,localizacao,depositoDescricao,depositoId,active,Math.max(0L,(saldo==null?0L:saldo.longValue())-active));
  }

}
