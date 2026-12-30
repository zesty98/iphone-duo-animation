package dev.gom.foldlight;
oneway interface IHalListener {
    void onSample(long timestampNs, int channel, float angle);
    void onState(int state);
}
