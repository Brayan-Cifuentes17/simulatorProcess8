package model;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

public class ProcessManager {
    private ArrayList<Process> initialProcesses;
    private ArrayList<Partition> partitions;
    private ArrayList<Log> executionLogs;
    private ArrayList<Partition> internalPartitions;  // ← NUEVO
    private ArrayList<Condensation> condensations;    // ← NUEVO

    public ProcessManager() {
        initialProcesses = new ArrayList<>();
        partitions = new ArrayList<>();
        executionLogs = new ArrayList<>();
        internalPartitions = new ArrayList<>();
        condensations = new ArrayList<>();
    }

    // ========== GESTIÓN DE PARTICIONES ==========
    
    public void addPartition(String name, long size) {
        Partition partition = new Partition(name, size);
        partitions.add(partition);
    }

    public void editPartition(String partitionName, long newSize) {
        Partition partition = findPartitionByName(partitionName);
        if (partition != null) {
            partition.setSize(newSize);
        }
    }

    public boolean partitionExists(String name) {
        return partitions.stream()
                .anyMatch(p -> p.getName().equalsIgnoreCase(name.trim()));
    }

    public void removePartition(String name) {
        partitions.removeIf(p -> p.getName().equalsIgnoreCase(name.trim()));
    }

    public Partition findPartitionByName(String name) {
        return partitions.stream()
                .filter(p -> p.getName().equalsIgnoreCase(name.trim()))
                .findFirst()
                .orElse(null);
    }

    public boolean hasPartitionAssignedProcesses(String partitionName) {
        return initialProcesses.stream()
                .anyMatch(p -> p.getPartition() != null && 
                         p.getPartition().getName().equalsIgnoreCase(partitionName));
    }

    public ArrayList<Partition> getPartitions() {
        return new ArrayList<>(partitions);
    }

    // ========== GESTIÓN DE PROCESOS ==========
    
    public void addProcess(String name, long time, Status status, long size) {
        Process process = new Process(name, time, status, size);  
        initialProcesses.add(process);
    }

    public boolean processExists(String name) {
        return initialProcesses.stream()
                .anyMatch(p -> p.getName().equalsIgnoreCase(name.trim()));
    }

    public void removeProcess(String name) {
        Process process = findProcessByName(name);
        if (process != null && process.getPartition() != null) {
            process.getPartition().removeProcess(process);
        }
        initialProcesses.removeIf(p -> p.getName().equalsIgnoreCase(name.trim()));
    }

    public void editProcess(int position, String processName, long newTime, 
                        Status newStatus, long newSize) {
        if (position >= 0 && position < initialProcesses.size()) {
            Process existingProcess = initialProcesses.get(position);
            if (existingProcess.getName().equalsIgnoreCase(processName)) {
                existingProcess.setOriginalTime(newTime);
                existingProcess.setStatus(newStatus);
                existingProcess.setSize(newSize);
            }
        }
    }

    private Process findProcessByName(String name) {
        return initialProcesses.stream()
                .filter(p -> p.getName().equalsIgnoreCase(name.trim()))
                .findFirst()
                .orElse(null);
    }

    public boolean isEmpty() {
        return initialProcesses.isEmpty();
    }

    public ArrayList<Process> getInitialProcesses() {
        return new ArrayList<>(initialProcesses);
    }

    // ========== SIMULACIÓN CON CONDENSACIÓN ==========
    
    public void runSimulation() {
        executionLogs.clear();
        condensations.clear();
        
        // Limpiar particiones
        for (Partition p : partitions) {
            p.clearExecutionData();
            p.setAvailable(false);
        }
        
        // ← ASIGNACIÓN AUTOMÁTICA 1:1
        assignPartitionsToProcesses();
        
        // Copiar particiones para trabajar
        internalPartitions = new ArrayList<>(partitions);
        
        // Registrar procesos iniciales
        for (Process p : initialProcesses) {
            addLog(p, Filter.INICIAL);
        }
        
        // Registrar particiones
        for (Partition part : partitions) {
            Process dummyProcess = new Process("", 0, Status.NO_BLOQUEADO, part.getSize());
            dummyProcess.setPartition(part);
            addLog(dummyProcess, Filter.PARTICIONES);
        }
        
        // Ordenar procesos por tiempo (MENOR A MAYOR)
        ArrayList<Process> processQueue = new ArrayList<>();
        for (Process p : initialProcesses) {
            processQueue.add(p.clone());
        }
        
       //processQueue.sort((p1, p2) -> Long.compare(p1.getOriginalTime(), p2.getOriginalTime()));
        
        // Ejecutar simulación
        executeSimulation(processQueue);
    }

    // ← NUEVO: Asignar particiones 1:1
    private void assignPartitionsToProcesses() {
        for (Process process : initialProcesses) {
            // Crear partición del tamaño exacto del proceso
            Partition partition = new Partition("Part" + (partitions.size() + 1), process.getSize());
            partition.addProcess(process);
            partition.setAvailable(false);  // Ocupada inicialmente
            partitions.add(partition);
            
            process.setPartition(partition);
            process.addToPartitionHistory(partition);
        }
    }

    // ← NUEVO: Ejecutar simulación con Round Robin
    private void executeSimulation(ArrayList<Process> processQueue) {
        while (!processQueue.isEmpty()) {
            Process currentProcess = processQueue.remove(0);
            
            // Estados: Listo → Despachar → En Ejecución
            addLog(currentProcess, Filter.LISTO);
            addLog(currentProcess, Filter.DESPACHAR);
            addLog(currentProcess, Filter.EN_EJECUCION);
            
            // Calcular tiempo a ejecutar
            long timeToExecute = Math.min(Constants.QUANTUM_TIME, currentProcess.getRemainingTime());
            
            // Registrar tiempo en la partición
            if (currentProcess.getPartition() != null) {
                currentProcess.getPartition().addExecutionTime(
                    currentProcess.getName(), 
                    timeToExecute
                );
            }
            
            currentProcess.subtractTime(Constants.QUANTUM_TIME);
            currentProcess.incrementCycle();
            
            // ¿Terminó?
            if (currentProcess.isFinished()) {
                addLog(currentProcess, Filter.FINALIZADO);
                
                // ← LIBERAR PARTICIÓN Y BUSCAR CONDENSACIÓN
                int partitionIndex = findPartitionIndex(currentProcess.getPartition());
                if (partitionIndex != -1) {
                    internalPartitions.get(partitionIndex).setAvailable(true);
                    reviewForCondensation(partitionIndex);
                }
                
                continue;
            }
            
            // No terminó
            if (currentProcess.isBlocked()) {
                addLog(currentProcess, Filter.TRANSICION_BLOQUEO);
                addLog(currentProcess, Filter.BLOQUEADO);
                addLog(currentProcess, Filter.DESPERTAR);
            } else {
                addLog(currentProcess, Filter.TIEMPO_EXPIRADO);
            }
            
            processQueue.add(currentProcess);
        }
    }

    //Buscar índice de partición en la lista interna
    private int findPartitionIndex(Partition partition) {
        if (partition == null) return -1;
        
        for (int i = 0; i < internalPartitions.size(); i++) {
            if (internalPartitions.get(i).getName().equals(partition.getName())) {
                return i;
            }
        }
        return -1;
    }

    // ← NUEVO: Revisar y ejecutar condensación
    private void reviewForCondensation(int position) {
        boolean upAvailable = false;
        boolean downAvailable = false;
        
        // ¿Partición de arriba está libre?
        if (position >= 1 && internalPartitions.get(position - 1).isAvailable()) {
            upAvailable = true;
        }
        
        // ¿Partición de abajo está libre?
        if (position < internalPartitions.size() - 1 && 
            internalPartitions.get(position + 1).isAvailable()) {
            downAvailable = true;
        }
        
        // Si no hay particiones adyacentes libres, no hacer nada
        if (!upAvailable && !downAvailable) {
            return;
        }
        
        Partition newPartition;
        Condensation condensation;
        String condensationName = "Cond" + (condensations.size() + 1);
        String newPartitionName = "Part" + (partitions.size() + 1);
        
        if (upAvailable && downAvailable) {
            //USIONAR 3 PARTICIONES
            condensation = new Condensation(
                condensationName,
                internalPartitions.get(position - 1),
                internalPartitions.get(position),
                internalPartitions.get(position + 1)
            );
            
            newPartition = new Partition(newPartitionName, condensation.getSize());
            newPartition.setAvailable(true);
            
            partitions.add(newPartition);
            condensations.add(condensation);
            
            // Reemplazar en la lista interna
            internalPartitions.remove(position + 1);
            internalPartitions.remove(position);
            internalPartitions.set(position - 1, newPartition);
            
        } else if (upAvailable) {
            //  FUSIONAR 2 (arriba + actual)
            condensation = new Condensation(
                condensationName,
                internalPartitions.get(position - 1),
                internalPartitions.get(position)
            );
            
            newPartition = new Partition(newPartitionName, condensation.getSize());
            newPartition.setAvailable(true);
            
            partitions.add(newPartition);
            condensations.add(condensation);
            
            internalPartitions.set(position - 1, newPartition);
            internalPartitions.remove(position);
            
        } else if (downAvailable) {
            //  FUSIONAR 2 (actual + abajo)
            condensation = new Condensation(
                condensationName,
                internalPartitions.get(position),
                internalPartitions.get(position + 1)
            );
            
            newPartition = new Partition(newPartitionName, condensation.getSize());
            newPartition.setAvailable(true);
            
            partitions.add(newPartition);
            condensations.add(condensation);
            
            internalPartitions.set(position, newPartition);
            internalPartitions.remove(position + 1);
        }
    }

    // ← NUEVO: Obtener condensaciones
    public ArrayList<Condensation> getCondensations() {
        return new ArrayList<>(condensations);
    }

    // ========== LOGS ==========
    
    private void addLog(Process process, Filter filter) {
        Log log = new Log(process, filter);
        executionLogs.add(log);
    }

    public List<Log> getLogsByFilter(Filter filter) {
        return executionLogs.stream()
                .filter(log -> log.getFilter() == filter)
                .collect(Collectors.toList());
    }

    public List<Log> getLogsByFilterAndPartition(Filter filter, String partitionName) {
        return executionLogs.stream()
                .filter(log -> log.getFilter() == filter && 
                       log.getPartition() != null &&
                       log.getPartition().getName().equalsIgnoreCase(partitionName))
                .collect(Collectors.toList());
    }

    public ArrayList<Log> getAllLogs() {
        return new ArrayList<>(executionLogs);
    }

    // ========== INFORMES ==========
    
    public List<PartitionFinalizationInfo> getPartitionFinalizationReport() {
        List<PartitionFinalizationInfo> report = new ArrayList<>();
        
        for (Partition partition : partitions) {
            String processNames = partition.getProcessHistoryString();
            long totalTime = partition.getTotalExecutionTime();
            
            PartitionFinalizationInfo info = new PartitionFinalizationInfo(
                partition.getName(),
                partition.getSize(),
                processNames,
                totalTime
            );
            report.add(info);
        }
        
        report.sort((p1, p2) -> Long.compare(p1.getTotalTime(), p2.getTotalTime()));
        
        return report;
    }

    public static class PartitionFinalizationInfo {
        private String name;
        private long size;
        private String processNames;
        private long totalTime;

        public PartitionFinalizationInfo(String name, long size, String processNames, long totalTime) {
            this.name = name;
            this.size = size;
            this.processNames = processNames;
            this.totalTime = totalTime;
        }

        public String getName() { return name; }
        public long getSize() { return size; }
        public String getProcessNames() { return processNames; }
        public long getTotalTime() { return totalTime; }
    }

   
    public void clearAll() {
        initialProcesses.clear();
        
        for (Partition p : partitions) {
            p.clearExecutionData();
        }
        
        partitions.clear();
        executionLogs.clear();
        internalPartitions.clear();
        condensations.clear();
    }

    public void clearLogs() {
        executionLogs.clear();
    }
}