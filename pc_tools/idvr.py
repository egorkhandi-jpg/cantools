# -*- coding: utf-8 -*-
"""Минимальный ELF32 (ARM) парсер + дизассемблер для libidvr.so.

Использование:
    from idvr import IdvrSo
    so = IdvrSo(r'C:\...\libidvr.so')
    so.disasm_func('Java_com_ankai_coredvr_AbstractDvr_nativeConnect')
    so.xrefs_to('ioctl')   # вызовы ioctl через PLT
"""
import struct
from capstone import Cs, CS_ARCH_ARM, CS_MODE_ARM, CS_MODE_THUMB

PLT_PREFIX = "Java_com_ankai_coredvr_AbstractDvr_"


class IdvrSo:
    def __init__(self, path):
        self.data = open(path, "rb").read()
        self._parse_elf()
        self.md_arm = Cs(CS_ARCH_ARM, CS_MODE_ARM)
        self.md_arm.detail = True
        self.md_thumb = Cs(CS_ARCH_ARM, CS_MODE_THUMB)
        self.md_thumb.detail = True
        self._funcs = None

    # ---- ELF ----
    def _parse_elf(self):
        d = self.data
        assert d[:4] == b"\x7fELF"
        (e_type, e_machine, e_version, e_entry, e_phoff, e_shoff,
         e_flags, e_ehsize, e_phentsize, e_phnum, e_shentsize,
         e_shnum, e_shstrndx) = struct.unpack_from("<HHIIIIIHHHHHH", d, 16)
        self.is_arm = e_machine == 40
        # program headers: vaddr -> file offset
        self.segs = []
        for i in range(e_phnum):
            off = e_phoff + i * e_phentsize
            p_type, p_offset, p_vaddr, p_paddr, p_filesz, p_memsz, p_flags, p_align = \
                struct.unpack_from("<IIIIIIII", d, off)
            if p_type == 1:  # PT_LOAD
                self.segs.append((p_vaddr, p_offset, p_filesz))
        # section headers
        self.sections = {}
        sh = []
        for i in range(e_shnum):
            off = e_shoff + i * e_shentsize
            sh.append(struct.unpack_from("<IIIIIIIIII", d, off))
        shstr = sh[e_shstrndx]
        strbase = shstr[4]
        for s in sh:
            name_off, s_type, s_flags, s_addr, s_offset, s_size, s_link, s_info, s_align, s_entsize = s
            name = d[strbase + name_off:d.index(b"\0", strbase + name_off)].decode()
            self.sections[name] = dict(type=s_type, addr=s_addr, offset=s_offset,
                                       size=s_size, link=s_link, entsize=s_entsize)

    def v2o(self, vaddr):
        # приоритет — точное попадание в секцию (избегает перекрытия LOAD-сегментов)
        best = None
        for name, s in self.sections.items():
            if s["type"] in (1, 14) and s["addr"] <= vaddr < s["addr"] + s["size"]:
                off = s["offset"] + (vaddr - s["addr"])
                if best is None or s["size"] < best[0]:
                    best = (s["size"], off)
        if best:
            return best[1]
        for v, o, sz in self.segs:
            if v <= vaddr < v + sz:
                return o + (vaddr - v)
        return None

    def read(self, vaddr, n):
        o = self.v2o(vaddr)
        return self.data[o:o + n]

    # ---- symbols ----
    def dynsym(self):
        out = {}
        sym = self.sections.get(".dynsym")
        if not sym:
            return out
        strsec = self.sections[".dynstr"]
        n = sym["size"] // 16
        for i in range(n):
            st_name, st_value, st_size, st_info, st_other, st_shndx = struct.unpack_from(
                "<IIIBBH", self.data, sym["offset"] + i * 16)
            if st_name == 0:
                continue
            end = self.data.index(b"\0", strsec["offset"] + st_name)
            name = self.data[strsec["offset"] + st_name:end].decode()
            out[name] = dict(value=st_value, size=st_size,
                             func=(st_info & 0x0F) == 2, shndx=st_shndx)
        return out

    def jni_funcs(self):
        syms = self.dynsym()
        return {k: v for k, v in syms.items() if k.startswith(PLT_PREFIX)}

    def imported(self):
        """Импортируемые символы (UND shndx=0)."""
        return {k: v for k, v in self.dynsym().items() if v["shndx"] == 0 and v["func"]}

    # ---- PLT ----
    def plt_map(self):
        """имя импорта -> адрес PLT-стаба (эвристика по .plt/.plt.got)."""
        syms = self.dynsym()
        relplt = self.sections.get(".rel.plt") or self.sections.get(".rela.plt")
        plt = self.sections.get(".plt")
        got = self.sections.get(".got")
        if not relplt or not plt:
            return {}
        out = {}
        dynsym_list = sorted(syms.items(), key=lambda kv: kv[1]["order"] if "order" in kv[1] else 0)
        # индексы символов из .rel.plt
        n = relplt["size"] // 8
        for i in range(n):
            r_offset, r_info = struct.unpack_from("<II", self.data, relplt["offset"] + i * 8)
            sym_idx = r_info >> 8
            # адрес PLT стаба: plt_addr + 20 + i*12 (типичная .plt ARM)
            stub = plt["addr"] + 20 + i * 12
            name = self._sym_by_index(sym_idx)
            if name:
                out[stub] = name
        return out

    def _sym_by_index(self, idx):
        sym = self.sections.get(".dynsym")
        strsec = self.sections[".dynstr"]
        if not sym:
            return None
        st_name, st_value, st_size, st_info, st_other, st_shndx = struct.unpack_from(
            "<IIIBBH", self.data, sym["offset"] + idx * 16)
        if st_name == 0:
            return None
        end = self.data.index(b"\0", strsec["offset"] + st_name)
        return self.data[strsec["offset"] + st_name:end].decode()

    # ---- disasm ----
    def _disasm_range(self, vaddr, size):
        code = self.read(vaddr, size)
        # эвристика: thumb если младший бит адреса функции = 1 в символе
        ins = list(self.md_thumb.disasm(code, vaddr))
        return ins

    def disasm_func(self, name, max_ins=400):
        syms = self.dynsym()
        s = syms.get(name)
        if not s:
            return None
        va = s["value"] & ~1
        thumb = (s["value"] & 1) == 1
        size = s["size"] or 200
        code = self.read(va, size)
        md = self.md_thumb if thumb else self.md_arm
        return list(md.disasm(code, va))[:max_ins]

    def disasm(self, vaddr, size, thumb=True):
        code = self.read(vaddr, size)
        md = self.md_thumb if thumb else self.md_arm
        return list(md.disasm(code, vaddr))
