package es.prescripcionejercicio;

import java.io.Serializable;

/**
 * Evaluación física realizada por el fisioterapeuta de evaluación.
 */
public class EvaluacionFisica implements Serializable {

    private static final long serialVersionUID = 1L;

    private Integer dolorEscala;
    private String limitacionFuncional;
    private String rangoMovimiento;
    private String observacionesPostura;
    private NivelFisico nivelMovilidad;
    private NivelFisico equilibrio;
    private NivelFisico fuerzaGeneral;
    private String recomendacionesFisio;
    private String comentarioFisioterapeuta;

    public EvaluacionFisica() {
    }

    public Integer getDolorEscala() {
        return dolorEscala;
    }

    public void setDolorEscala(Integer dolorEscala) {
        this.dolorEscala = dolorEscala;
    }

    public String getLimitacionFuncional() {
        return limitacionFuncional;
    }

    public void setLimitacionFuncional(String limitacionFuncional) {
        this.limitacionFuncional = limitacionFuncional;
    }

    public String getRangoMovimiento() {
        return rangoMovimiento;
    }

    public void setRangoMovimiento(String rangoMovimiento) {
        this.rangoMovimiento = rangoMovimiento;
    }

    public String getObservacionesPostura() {
        return observacionesPostura;
    }

    public void setObservacionesPostura(String observacionesPostura) {
        this.observacionesPostura = observacionesPostura;
    }

    public NivelFisico getNivelMovilidad() {
        return nivelMovilidad;
    }

    public void setNivelMovilidad(NivelFisico nivelMovilidad) {
        this.nivelMovilidad = nivelMovilidad;
    }

    public NivelFisico getEquilibrio() {
        return equilibrio;
    }

    public void setEquilibrio(NivelFisico equilibrio) {
        this.equilibrio = equilibrio;
    }

    public NivelFisico getFuerzaGeneral() {
        return fuerzaGeneral;
    }

    public void setFuerzaGeneral(NivelFisico fuerzaGeneral) {
        this.fuerzaGeneral = fuerzaGeneral;
    }

    public String getRecomendacionesFisio() {
        return recomendacionesFisio;
    }

    public void setRecomendacionesFisio(String recomendacionesFisio) {
        this.recomendacionesFisio = recomendacionesFisio;
    }

    public String getComentarioFisioterapeuta() {
        return comentarioFisioterapeuta;
    }

    public void setComentarioFisioterapeuta(String comentarioFisioterapeuta) {
        this.comentarioFisioterapeuta = comentarioFisioterapeuta;
    }

}
