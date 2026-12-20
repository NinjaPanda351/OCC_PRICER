package com.cardpricer.service;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.util.LinkedHashMap;
import java.util.Map;

/** Common bounded image loading for previews and high-value verification. */
public final class CardImageLoader {
    private CardImageLoader() {}
    /** Downloaded files, so changing layout or reopening a preview does not fetch a card again. */
    private static final Map<String,byte[]> recent=new LinkedHashMap<>(64,0.75f,true);
    private static final int RECENT_LIMIT=32*1024*1024;
    private static int recentBytes;

    public static BufferedImage read(String url) throws IOException {
        URI uri=URI.create(url);
        if (!"https".equalsIgnoreCase(uri.getScheme())) throw new IOException("Card images require HTTPS");
        byte[] bytes;
        synchronized(recent) { bytes=recent.get(url); }
        boolean downloaded=bytes==null;
        if(downloaded) bytes=download(uri);
        if(Thread.currentThread().isInterrupted())throw new InterruptedIOException("Image request cancelled");
        BufferedImage image=decode(bytes);
        if(downloaded) remember(url,bytes);
        return image;
    }

    /** Reading each response to the end and closing only the stream lets the next image reuse the connection. */
    private static byte[] download(URI uri) throws IOException {
        HttpURLConnection connection=(HttpURLConnection)uri.toURL().openConnection();
        connection.setConnectTimeout(10_000);connection.setReadTimeout(10_000);
        boolean reusable=false;
        try(var input=connection.getInputStream()) {
            byte[] bytes=input.readNBytes(8*1024*1024+1);
            if(bytes.length>8*1024*1024)throw new IOException("Image too large");
            reusable=true;
            return bytes;
        } finally { if(!reusable) connection.disconnect(); }
    }

    private static BufferedImage decode(byte[] bytes) throws IOException {
        try(var imageInput=new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers=ImageIO.getImageReaders(imageInput);
            if(!readers.hasNext())throw new IOException("Unsupported image");
            var reader=readers.next();
            try {
                reader.setInput(imageInput);
                if((long)reader.getWidth(0)*reader.getHeight(0)>20_000_000L)throw new IOException("Image dimensions too large");
                return reader.read(0);
            }finally{reader.dispose();}
        }
    }

    private static void remember(String url,byte[] bytes) {
        synchronized(recent) {
            byte[] previous=recent.put(url,bytes);
            recentBytes+=bytes.length-(previous==null?0:previous.length);
            var oldest=recent.values().iterator();
            while(recentBytes>RECENT_LIMIT) { recentBytes-=oldest.next().length;oldest.remove(); }
        }
    }
}
