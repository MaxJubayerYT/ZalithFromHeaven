package net.kdt.pojavlaunch.progresskeeper;

public class ProgressState {
    int progress;
    int resid;
    Object[] varArg;

    public int getProgress() {
        return progress;
    }

    public int getResid() {
        return resid;
    }

    public Object[] getVarArg() {
        return varArg;
    }
}
