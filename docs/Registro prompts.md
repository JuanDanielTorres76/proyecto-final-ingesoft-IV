# Anexo IAG (Nivel 3) · Registro de prompts

Herramienta: Claude (Anthropic), usado como apoyo de análisis, planeación y revisión. Las decisiones de arquitectura y la implementación fueron validadas por el equipo.

| # | Fase | Prompt (resumen) | Para qué se usó | Qué se hizo con la respuesta |
|---|---|---|---|---|
| 1 | Planeación | Entender el enunciado y la rúbrica del proyecto final y planificarlo en fases | Plan de trabajo por fases y riesgos | Se adoptó el plan de 7 pasos |
| 2 | Fase 1 | Revisar el CUC y el Deployment del Parcial 2 y encontrar oportunidades de mejora | Lista de mejoras en CUC, Deployment y escenarios QAW | Pendiente de aplicar en Visual Paradigm |
| 3 | Fase 1 | Revisión crítica del CUC corregido en Visual Paradigm, paso a paso | Detectar errores de notación (estereotipos, extend/include, generalización) y casos de uso faltantes | El equipo aplicó los cambios en el modelo; la IA solo revisó capturas |
| 4 | Fase 1 | Tomar la matriz RAS del Parcial 2 como base y proponer la versión refinada, la priorización de drivers y los trade-offs | Borrador de Matriz_Drivers_SmartGrid_AMI.xlsx (4 hojas) | Pendiente de revisión y ajuste por el equipo |
| 5 | Fase 1 | Reformular los escenarios QAW del Parcial 2 en 6 partes, con medida de producción y del prototipo, cubriendo los cuatro temas del enunciado | Borrador de Escenarios_QAW.pdf | Pendiente de revisión por el equipo |
| 6 | Fase 2 | Proponer el estilo macro y las fichas de patrones (driver, fuerzas, funcionamiento, mapeo a componentes y clases, trade-offs, contraste con el monolito) | Borrador de Estilos_y_Patrones.pdf | Pendiente de revisión por el equipo |
| 7 | Fase 4 | Generar un dataset anual simulado robusto (topología de Cali, consumo realista, pérdidas técnicas y no técnicas, cortes, sobrecargas, fallas de comunicación) | Script generar_dataset.py y datos del sector piloto | El equipo revisó el volumen y el realismo; el script es reproducible con semilla fija |
| 8 | Fase 4 | Implementar los contratos Slice (IngestaAMI, Analitica) y el simulador concurrente AMI con escenarios normal, Last Gasp, rampa y falla de red, y Reliable Messaging en el concentrador | Código de src/contratos y src/simulador-ami | El equipo compila y ejecuta el simulador; se probó con 20.000 medidores y hasta 16.000 datagramas/s |
