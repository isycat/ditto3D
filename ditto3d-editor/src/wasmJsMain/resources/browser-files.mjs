export default {
    bytes: size => new Uint8Array(size),
    pixels: size => new Int32Array(size),
    length: array => array.length,
    get: (array, index) => array[index],
    set: (array, index, value) => {
        array[index] = value;
    },
    pick(accept) {
        return new Promise(resolve => {
            const input = document.createElement("input");
            input.type = "file";
            input.accept = accept;
            input.hidden = true;
            document.body.append(input);
            const finish = file => {
                input.remove();
                resolve(file);
            };
            input.oncancel = () => finish(null);
            input.onchange = () => finish(input.files[0] || null);
            input.click();
        });
    },
    read: file => file.arrayBuffer().then(buffer => new Uint8Array(buffer)),
    download(name, bytes) {
        const url = URL.createObjectURL(new Blob([bytes]));
        const link = document.createElement("a");
        link.href = url;
        link.download = name;
        link.click();
        setTimeout(() => URL.revokeObjectURL(url), 60000);
    }
};
