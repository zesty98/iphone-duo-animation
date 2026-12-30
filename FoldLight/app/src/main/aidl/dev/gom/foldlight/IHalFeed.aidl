package dev.gom.foldlight;
import dev.gom.foldlight.IHalListener;
interface IHalFeed {
    oneway void start(IHalListener client) = 1;
    oneway void destroy() = 16777114;
}
